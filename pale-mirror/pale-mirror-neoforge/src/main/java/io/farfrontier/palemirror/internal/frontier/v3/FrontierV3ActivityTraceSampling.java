package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.internal.frontier.v3.trace.*;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Mob;

/** Read-only composition: shared body/equipment/authority facts plus the registered field producer. */
final class FrontierV3ActivityTraceSampling {
    private FrontierV3ActivityTraceSampling() { }
    static void sample(MinecraftServer server, ActivityTrace.Scope scope) {
        var host=FrontierV3PersistentHosts.get(server);if(host==null)return;
        var level=FrontierV3PhysicalWorld.require(server);var tick=level.getGameTime();
        ActivityTrace.record(scope,null,"capture",ActivityTrace.Kind.CAPTURE,"HEARTBEAT","","",tick,-1,"",Map.of("serverTick",server.getTickCount()));
        for(var resident:host.residents().values()) {
            if(!resident.declaration().settlementId().equals(scope.settlement()))continue;
            resident.authorityView().ifPresent(value->ActivityTraceOwners.authority(scope.incarnation(),value.state()));
            var body=resident.bodyView().orElse(null);var authority=resident.authorityView().orElse(null);
            if(body==null || authority==null || authority.state().current().isEmpty())continue;
            var execution=authority.state().current().orElseThrow().execution();
            var entity=level.getEntity(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(scope.world(),resident.declaration().id()));
            var travel = body.state().travel().map(value -> value.journey());
            String mode=entity instanceof Mob?"HOT":travel.isPresent()?"COLD":"UNOBSERVED";
            var observed=entity instanceof Mob mob?mob.position():null;
            ActivityTrace.record(scope,execution,"body",ActivityTrace.Kind.SAMPLE,body.state().body().location().condition().status().name(),"","body",tick,body.sequence(),mode,
                    Map.of("canonical",body.state().body().location().supportingSurface().toString(),"nativePosition",observed==null?"":observed.toString(),
                            "travelling",travel.isPresent(),"bodyEpoch",body.state().body().recovery().current().values().stream().mapToLong(value->value.authorityEpoch()).findFirst().orElse(-1),
                            "travelDepartedAt",travel.map(value->value.departedAtTick()).orElse(-1L),
                            "travelArrivalAt",travel.map(value->value.arrivalTick()).orElse(-1L),
                            "travelTicksPerEdge",travel.filter(io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute.class::isInstance)
                                    .map(value->((io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute)value).ticksPerEdge()).orElse(-1L),
                            "travelRouteEdges",travel.map(value->value.waypointCount()-1).orElse(-1),
                            "travelAsOf",travel.map(value->value.pointAt(Math.max(tick,value.departedAtTick())).toString()).orElse("")));
            if(entity instanceof Mob mob) {
                var nav=FrontierV3MinecraftGoalNavigation.observation(mob);
                ActivityTrace.record(scope,execution,"navigation",ActivityTrace.Kind.SAMPLE,nav.status(),"","native",tick,body.sequence(),"HOT",Map.of("detail",nav.reason()));
            }
        }
        host.diagnosticOwners().ifPresent(owners->{
            var economy = owners.economies().get(scope.settlement());
            if (economy != null) for (var preparation : economy.executionPreparations.get()) {
                var dependency = preparation.condition().dependency();
                if (!(dependency instanceof io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency calculation)) continue;
                var facts = new java.util.LinkedHashMap<String, Object>();
                facts.put("resultKey", calculation.resultKey()); facts.put("scope", preparation.scope());
                facts.put("capturedTick", preparation.capturedTick()); facts.put("current", preparation.current());
                preparation.service().ifPresent(service -> facts.put("service", service));
                ActivityTrace.record(scope, null, "economic-calculation", ActivityTrace.Kind.SAMPLE, preparation.phase(), "ACTUAL_FUTURE",
                        calculation.resultKey(), tick, preparation.generation(), "SERVICE_MEASUREMENT", facts);
            }
            var fields=owners.cultivations().get(scope.settlement());
            if(fields!=null)fields.state().ifPresent(state->CultivationActivityTrace.state(scope,state,tick));
            var mines=owners.extractions().get(scope.settlement());
            if(mines!=null)mines.state().ifPresent(state->MiningActivityTrace.state(scope,state,tick));
            for(var equipment:owners.homeEquipment(scope.settlement()))equipment.state().ifPresent(state->ActivityTraceOwners.equipment(scope.incarnation(),state));
        });
    }
}
