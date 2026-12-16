package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** Stable codecs for the one owner of retained-route repair. */
final class RouteMaintenancePayloadCodecs {
    private RouteMaintenancePayloadCodecs() { }
    static PayloadCodec approachPlanned() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_maintenance_assembly_approach_planned"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            var value = (RouteMaintenanceAssemblyApproachPlanned) payload;
            FrontierValueCodec.writeSubject(output, value.maintenanceId()); ActorExecutionStateCodec.writeGroup(output, value.executions());
            EngineeringApproachSelectionCodec.write(output, value.selection());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input ->
                new RouteMaintenanceAssemblyApproachPlanned(FrontierValueCodec.readSubject(input).value(),
                        ActorExecutionStateCodec.readGroup(input), EngineeringApproachSelectionCodec.read(input))); }
    }; }
    static PayloadCodec started() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_maintenance_started"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            RouteMaintenance maintenance = ((RouteMaintenanceStarted) payload).maintenance(); RouteMaintenanceStateCodec.write(output, Map.of(maintenance.id(), maintenance)); ActorExecutionStateCodec.writeGroup(output,
                    ((RouteMaintenanceStarted) payload).executions());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
            Map<SubjectId, RouteMaintenance> values = RouteMaintenanceStateCodec.read(input);
            if (values.size() != 1) throw new IllegalArgumentException("route maintenance start payload requires one operation");
            return new RouteMaintenanceStarted(values.values().iterator().next(), ActorExecutionStateCodec.readGroup(input));
        }); }
    }; }
    static PayloadCodec materialLoaded() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_maintenance_material_loaded"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            RouteMaintenanceMaterialLoaded loaded = (RouteMaintenanceMaterialLoaded) payload;
            FrontierValueCodec.writeSubject(output, loaded.maintenanceId()); FrontierValueCodec.writeSubject(output, loaded.cargo().id());
            FrontierValueCodec.writeSubject(output, loaded.cargo().ownerId()); FrontierValueCodec.writeSubject(output, loaded.cargo().itemIds().getFirst());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new RouteMaintenanceMaterialLoaded(
                FrontierValueCodec.readSubject(input).value(), new CargoBatch(FrontierValueCodec.readSubject(input).value(),
                FrontierValueCodec.readSubject(input).value(), java.util.List.of(FrontierValueCodec.readSubject(input).value())))); }
    }; }
    static PayloadCodec assemblyStarted() { return assembly("frontier.route_maintenance_assembly_started", (id, assembly, executions, work, arrival) -> {
        EngineeringArrivalCodec.requireAbsent(arrival);
        return new RouteMaintenanceAssemblyStarted(id, assembly, executions, work);
    }); }
    static PayloadCodec assemblyAdvanced() { return assembly("frontier.route_maintenance_assembly_advanced", RouteMaintenanceAssemblyAdvanced::new); }
    static PayloadCodec closed() { return new PayloadCodec() {
        @Override public String type() { return "frontier.route_maintenance_closed"; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> { var value = (RouteMaintenanceClosed) payload;
                FrontierValueCodec.writeSubject(output, value.maintenanceId()); ActorExecutionStateCodec.writeGroup(output, value.executions()); }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input ->
                new RouteMaintenanceClosed(FrontierValueCodec.readSubject(input).value(), ActorExecutionStateCodec.readGroup(input))); }
    }; }
    private interface AssemblyFactory { FrontierPayload apply(SubjectId id, EngineeringWorkAssembly assembly, io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup executions,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup> workExecutions,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.EngineeringHotArrival> arrival); }
    private static PayloadCodec assembly(String type, AssemblyFactory factory) { return new PayloadCodec() {
        @Override public String type() { return type; }
        @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
            SubjectId id; EngineeringWorkAssembly assembly; io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup executions; java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup> work;
            if (payload instanceof RouteMaintenanceAssemblyStarted started) { id = started.maintenanceId(); assembly = started.assembly(); executions = started.executions(); work = started.workExecutions(); }
            else if (payload instanceof RouteMaintenanceAssemblyAdvanced advanced) { id = advanced.maintenanceId(); assembly = advanced.assembly(); executions = advanced.executions(); work = advanced.workExecutions(); }
            else throw new IllegalArgumentException("route maintenance assembly codec received foreign payload");
            FrontierValueCodec.writeSubject(output, id); RouteConstructionPayloadCodecs.writeAssembly(output, assembly); ActorExecutionStateCodec.writeGroup(output, executions); ActorExecutionStateCodec.writeOptionalGroup(output, work);
            EngineeringArrivalCodec.write(output, payload instanceof RouteMaintenanceAssemblyAdvanced advanced ? advanced.hotArrival() : java.util.Optional.empty());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> factory.apply(
                FrontierValueCodec.readSubject(input).value(), RouteConstructionPayloadCodecs.readAssembly(input), ActorExecutionStateCodec.readGroup(input),
                ActorExecutionStateCodec.readOptionalGroup(input), EngineeringArrivalCodec.read(input))); }
    }; }
}
