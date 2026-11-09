package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;

/** Read-only bounded layout summary; neither a placement nor a bed assignment authority. */
final class FrontierV3SettlementLayoutDiagnostic {
    static String render(String id, io.farfrontier.palemirror.frontier.v3.api.FrontierScheduleView checkpoint, FrontierWorldState state) {
        var subject=new io.farfrontier.palemirror.frontier.v3.api.SubjectId(id);
        var home=state.bootstrap().settlements().stream().filter(value->value.id().equals(subject)).findFirst();
        return home.map(value->FrontierV3DiagnosticJson.base("settlement_layout",id,checkpoint)+",\"status\":\"ok\",\"layout\":"
                +FrontierV3SettlementLayoutDiagnostic.read(state,value)+"}")
                .orElseGet(()->FrontierV3DiagnosticJson.unavailable("settlement_layout",id,checkpoint,"not_found"));
    }
    static String read(FrontierWorldState state, Settlement home) {
        var layout = home.layout();
        var houses =
                home.structures().stream().filter(s -> s.kind() == StructureKind.HOUSING).toList();
        var house = houses.getFirst().anchor();
        return "{\"revision\":"
                + layout.revision()
                + ",\"anchor\":" + point(home.anchor()) + ",\"overviewView\":" + point(home.anchor().offset(0,110,0))
                + ",\"scheme\":\""
                + layout.scheme()
                + "\",\"plots\":"
                + layout.plots().size()
                + ",\"houses\":"
                + houses.size()
                + ",\"declaredHousingBeds\":"
                + SettlementBeds.declaredCapacity(home)
                + ",\"availableHousingBeds\":"
                + SettlementFacilityCapability.housingCapacity(state, home.id())
                + ",\"pavingCells\":"
                + layout.paving().size()
                + ",\"extensionFronts\":"
                + layout.extensionFronts().size()
                + ",\"firstHousingAnchor\":{\"x\":"
                + house.x()
                + ",\"y\":"
                + house.y()
                + ",\"z\":"
                + house.z()
                + "},\"facilities\":" + facilities(state, home) + "}";
    }

    /** Read-only authoring landmarks, never role or execution dispatch identities. */
    private static String facilities(FrontierWorldState state, Settlement home) {
        var values = new java.util.LinkedHashMap<StructureKind, SettlementStructure>();
        home.structures().forEach(building -> values.putIfAbsent(building.kind(), building));
        return values.entrySet().stream().map(entry -> {
            var building = entry.getValue();
            var spatial = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(building);
            var port = spatial.primaryEntrance();
            var secondary = spatial.entrances().values().stream().filter(other -> !other.equals(port)).findFirst()
                    .map(other -> point(other.thresholdSurface().support().offset(0,1,0))).orElse("null");
            var front = port.exteriorApproach().getFirst().support();
            var direction = building.facing();
            var view = front.offset(direction.x() * 12, 3, direction.z() * 12);
            // This observer point can be beyond the building's prepared terrace.
            // Retain the actual exterior terrain height instead of viewing from inside a hill.
            var ground=state.bootstrap().terrain().knownSupportYAt(view.x(),view.z());
            var facade=ground.isEmpty()?"null":point(new BlockPosition(view.x(),Math.max(view.y(),ground.getAsInt()+2),view.z()));
            return "\"" + entry.getKey().name() + "\":{\"id\":\"" + building.id().value()
                    + "\",\"anchor\":" + point(building.anchor()) + ",\"entrance\":" + point(port.thresholdSurface().support().offset(0, 1, 0))
                    + ",\"exterior\":" + point(front.offset(0,1,0))
                    + ",\"secondaryEntrance\":" + secondary
                    + ",\"interior\":" + point(port.interiorConnector().support().offset(0, 1, 0))
                    + ",\"floor\":" + point(port.interiorConnector().support())
                    + ",\"integrity\":\"" + state.structureConditions().get(building.id()) + "\",\"damagedCells\":"
                    + state.structureDamage().getOrDefault(building.id(), StructureDamage.empty(building.id())).cells().size()
                    + ",\"facadeView\":" + facade + "}";
        }).collect(java.util.stream.Collectors.joining(",", "{", "}"));
    }
    private static String point(BlockPosition p) { return "{\"x\":" + p.x() + ",\"y\":" + p.y() + ",\"z\":" + p.z() + "}"; }

    private FrontierV3SettlementLayoutDiagnostic() {}
}
