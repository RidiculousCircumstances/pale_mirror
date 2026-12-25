package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementRouteOwnershipTest {
    @Test void routeProjectionCannotInventAnotherDeckInsideFinishedStreetColumnsOrRebuildThem() {
        var bootstrap=FrontierBootstrapper.create(new WorldId("frontier:route-street-ownership"),139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
        var town=bootstrap.settlements().getFirst();
        var topology=RouteTopology.initial();
        var route=FrontierRouteNetwork.settlementWaypoints(bootstrap,town.id());
        var paving=town.layout().paving().stream().filter(p->town.layout().plots().values().stream().noneMatch(plot->
                p.x()>=plot.bounds().min().x() && p.x()<plot.bounds().max().x()
                        && p.z()>=plot.bounds().min().z() && p.z()<plot.bounds().max().z()))
                .filter(p->route.stream().anyMatch(q->q.x()==p.x() && q.z()==p.z())).findFirst().orElseThrow();
        for(int dy:new int[]{-2,0,2}) {
            var proposed=paving.offset(0,dy,0);
            assertTrue(SettlementLandIndex.reservesColumn(bootstrap,proposed));
            assertFalse(FrontierRouteNetwork.isSurfaceCell(bootstrap,topology,proposed));
            assertFalse(FrontierRouteNetwork.isFoundationCell(bootstrap,topology,proposed));
            assertFalse(FrontierRouteNetwork.surfaceCells(bootstrap,topology).contains(proposed));
        }
        assertTrue(FrontierRouteNetwork.surfaceAt(bootstrap,topology,paving.x(),paving.z()).isEmpty(),
                "the shared street owner supplies the real graded support, not the widened route centreline");
        assertTrue(FrontierRouteNetwork.constructionCells(bootstrap,topology,town.id(),route).isEmpty(),
                "retaining an active route cannot order reconstruction of somebody else's finished street");
        assertFalse(FrontierRouteNetwork.surfaceCells(bootstrap,topology).isEmpty(),"external roads retain their own projection");
    }
}
