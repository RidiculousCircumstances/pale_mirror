package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CourierRouteTest {
    private static SurfaceAnchor at(int x) { return SurfaceAnchor.at(x, 70, 0); }
    private static CourierRoute.Leg goods(int from, int to, boolean loaded) { return new CourierRoute.Leg(at(from), at(to), loaded, false); }
    private static CourierRoute.Leg tool(int from, int to, boolean loaded) { return new CourierRoute.Leg(at(from), at(to), loaded, true); }

    @Test void aLoadOnTheWayAddsNoWalk() {
        var plan = CourierRoute.plan(at(0), List.of(goods(0, 30, false), goods(10, 20, false)));
        assertEquals(new CourierRoute.Plan(30, 0, at(30)), plan);
    }
    @Test void aNearPickupComesBeforeAFarDelivery() {
        var plan = CourierRoute.plan(at(0), List.of(goods(0, 30, true), goods(5, 30, false)));
        assertEquals(1, plan.first());
        assertEquals(30, plan.distance());
        assertEquals(new CourierRoute.Plan(80, 0, at(30)), CourierRoute.plan(at(0), List.of(goods(0, 30, true), goods(5, 30, false)), true),
                "a stop already begun is finished first");
    }
    @Test void oneHandCarriesOneToolAtATime() {
        assertEquals(20, CourierRoute.plan(at(0), List.of(goods(0, 20, false), goods(0, 20, false))).distance());
        assertEquals(60, CourierRoute.plan(at(0), List.of(tool(0, 20, false), tool(0, 20, false))).distance());
        assertEquals(20, CourierRoute.plan(at(0), List.of(tool(0, 20, false), goods(0, 20, false))).distance(), "goods travel in a pocket beside the tool");
    }
}
