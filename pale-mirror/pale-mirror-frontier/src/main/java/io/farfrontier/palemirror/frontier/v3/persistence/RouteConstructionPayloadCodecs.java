package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Payload encodings for candidate admission and explicit topology cutover. */
final class RouteConstructionPayloadCodecs {
    private RouteConstructionPayloadCodecs() { }
    static PayloadCodec approachPlanned() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_construction_assembly_approach_planned"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            var value = (RouteConstructionAssemblyApproachPlanned) payload;
            FrontierValueCodec.writeSubject(output, value.projectId()); ActorExecutionStateCodec.writeGroup(output, value.executions());
            EngineeringApproachSelectionCodec.write(output, value.selection());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input ->
                new RouteConstructionAssemblyApproachPlanned(FrontierValueCodec.readSubject(input).value(),
                        ActorExecutionStateCodec.readGroup(input), EngineeringApproachSelectionCodec.read(input))); }
    }; }
    static PayloadCodec started() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_construction_started"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> { var value = (RouteConstructionStarted) payload; write(output, value.project());
                ActorExecutionStateCodec.writeOptionalGroup(output, value.executions()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                input -> new RouteConstructionStarted(read(input), ActorExecutionStateCodec.readOptionalGroup(input))); }
    }; }
    static PayloadCodec cutover() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_topology_cutover"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> { var value = (RouteTopologyCutover) payload; FrontierValueCodec.writeString(output,
                value.projectId().value()); ActorExecutionStateCodec.writeOptionalGroup(output, value.executions()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new RouteTopologyCutover(new SubjectId(FrontierValueCodec.readString(input)),
                ActorExecutionStateCodec.readOptionalGroup(input))); }
    }; }
    static PayloadCodec materialLoaded() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_construction_material_loaded"; }
        @Override public byte[] encode(FrontierPayload payload) {
            RouteConstructionMaterialLoaded loaded = (RouteConstructionMaterialLoaded) payload;
            return FrontierPayloadIO.encodePayload(output -> {
                FrontierValueCodec.writeSubject(output, loaded.projectId()); FrontierValueCodec.writeSubject(output, loaded.cargo().id());
                FrontierValueCodec.writeSubject(output, loaded.cargo().ownerId()); output.writeByte(loaded.cargo().itemIds().size());
                for (SubjectId item : loaded.cargo().itemIds()) FrontierValueCodec.writeSubject(output, item);
            });
        }
        @Override public FrontierPayload decode(byte[] bytes) {
            return FrontierPayloadIO.decodePayload(bytes, input -> {
                SubjectId project = FrontierValueCodec.readSubject(input).value(); SubjectId cargo = FrontierValueCodec.readSubject(input).value();
                SubjectId owner = FrontierValueCodec.readSubject(input).value(); int count = input.readUnsignedByte();
                if (count < 1 || count > 64) throw new IllegalArgumentException("route construction cargo payload has invalid item count");
                List<SubjectId> items = new ArrayList<>(); for (int index = 0; index < count; index++) items.add(FrontierValueCodec.readSubject(input).value());
                return new RouteConstructionMaterialLoaded(project, new CargoBatch(cargo, owner, items));
            });
        }
    }; }
    static PayloadCodec assemblyStarted() { return assembly("frontier.route_construction_assembly_started", (id, assembly, executions, work, arrival) -> {
        EngineeringArrivalCodec.requireAbsent(arrival);
        return new RouteConstructionAssemblyStarted(id, assembly, executions, work);
    }); }
    static PayloadCodec assemblyAdvanced() { return assembly("frontier.route_construction_assembly_advanced", RouteConstructionAssemblyAdvanced::new); }

    private interface AssemblyFactory { FrontierPayload apply(SubjectId id, EngineeringWorkAssembly assembly, io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup executions,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup> workExecutions,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.EngineeringHotArrival> arrival); }
    private static PayloadCodec assembly(String type, AssemblyFactory factory) {
        return new PayloadCodec() {
            @Override public String type() { return type; }
            @Override public byte[] encode(FrontierPayload payload) {
                SubjectId project; EngineeringWorkAssembly assembly; io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup executions;
                        java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup> work;
                if (payload instanceof RouteConstructionAssemblyStarted started) { project = started.projectId(); assembly = started.assembly(); executions = started.executions(); work = started.workExecutions(); }
                else if (payload instanceof RouteConstructionAssemblyAdvanced advanced) { project = advanced.projectId(); assembly = advanced.assembly(); executions = advanced.executions(); work = advanced.workExecutions(); }
                else throw new IllegalArgumentException("route construction assembly codec received foreign payload");
                return FrontierPayloadIO.encodePayload(output -> { FrontierValueCodec.writeSubject(output, project); writeAssembly(output, assembly); ActorExecutionStateCodec.writeGroup(output,
                        executions); ActorExecutionStateCodec.writeOptionalGroup(output, work);
                        EngineeringArrivalCodec.write(output, payload instanceof RouteConstructionAssemblyAdvanced advanced ? advanced.hotArrival() : java.util.Optional.empty()); });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> factory.apply(FrontierValueCodec.readSubject(input).value(), readAssembly(input), ActorExecutionStateCodec.readGroup(input),
                        ActorExecutionStateCodec.readOptionalGroup(input), EngineeringArrivalCodec.read(input)));
            }
        };
    }
    private static void write(DataOutputStream output, RouteConstruction project) throws IOException {
        FrontierValueCodec.writeString(output, project.id().value()); FrontierValueCodec.writeString(output, project.settlementId().value());
        output.writeByte(0xFF); output.writeBoolean(project.team().isPresent());
        if (project.team().isPresent()) writeTeam(output, project.team().orElseThrow());
        output.writeByte(project.status().wireTag()); output.writeShort(project.confirmedCells()); output.writeByte(project.waypoints().size());
        for (BlockPosition waypoint : project.waypoints()) FrontierValueCodec.writePosition(output, waypoint);
    }
    private static RouteConstruction read(DataInputStream input) throws IOException {
        SubjectId id = new SubjectId(FrontierValueCodec.readString(input)), settlement = new SubjectId(FrontierValueCodec.readString(input));
        int marker = input.readUnsignedByte();
        java.util.Optional<EngineeringRecoveryTeam> team = java.util.Optional.empty();
        int status;
        if (marker != 0xFF) throw new IllegalArgumentException("obsolete construction admission schema");
        if (input.readBoolean()) team = java.util.Optional.of(readTeam(input));
        status = input.readUnsignedByte();
        int confirmed = input.readUnsignedShort(), points = input.readUnsignedByte();
        if (status >= RouteConstructionStatus.values().length || points < RouteTopology.MIN_WAYPOINTS || points > RouteTopology.MAX_WAYPOINTS) {
            throw new IllegalArgumentException("route construction payload is invalid");
        }
        List<BlockPosition> waypoints = new ArrayList<>(); for (int index = 0; index < points; index++) waypoints.add(FrontierValueCodec.readPosition(input));
        return new RouteConstruction(id, settlement, waypoints, confirmed, FrontierWireTags.require(RouteConstructionStatus.class, status), java.util.Optional.empty(), team);
    }

    private static void writeTeam(DataOutputStream output, EngineeringRecoveryTeam team) throws IOException {
        FrontierValueCodec.writeSubject(output, team.id()); FrontierValueCodec.writeSubject(output, team.ownerId());
        FrontierValueCodec.writeSubject(output, team.settlementId()); FrontierValueCodec.writeSubject(output, team.leaderId());
        output.writeByte(team.memberIds().size());
        for (SubjectId member : team.memberIds()) FrontierValueCodec.writeSubject(output, member);
    }

    private static EngineeringRecoveryTeam readTeam(DataInputStream input) throws IOException {
        SubjectId id = FrontierValueCodec.readSubject(input).value(); SubjectId owner = FrontierValueCodec.readSubject(input).value();
        SubjectId settlement = FrontierValueCodec.readSubject(input).value(); SubjectId leader = FrontierValueCodec.readSubject(input).value();
        int count = input.readUnsignedByte();
        if (count < EngineeringRecoveryTeam.MIN_MEMBERS || count > EngineeringRecoveryTeam.MAX_MEMBERS) throw new IllegalArgumentException("route construction team payload has invalid size");
        List<SubjectId> members = new ArrayList<>(); for (int index = 0; index < count; index++) members.add(FrontierValueCodec.readSubject(input).value());
        return new EngineeringRecoveryTeam(id, owner, settlement, leader, members);
    }

    static void writeAssembly(DataOutputStream output, EngineeringWorkAssembly assembly) throws IOException {
        RouteConstructionStateCodec.writeAssembly(output, assembly);
    }
    static EngineeringWorkAssembly readAssembly(DataInputStream input) throws IOException {
        return RouteConstructionStateCodec.readAssembly(input);
    }
}
