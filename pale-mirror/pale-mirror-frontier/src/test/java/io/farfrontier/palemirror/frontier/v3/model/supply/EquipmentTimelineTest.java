package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentTimelineTest {
    @Test void oneToolWaitsForDeliveryAndRepairAndARejectedBranchDoesNotLockIt() {
        var item = new EquipmentTimeline.Item("hoe", "store", 1250, 10);
        var use = new EquipmentTimeline.Use(List.of(item), false, OptionalLong.empty());
        var times = new EquipmentTimeline();
        assertFalse(times.occupy(use, 9, 15));
        assertTrue(times.occupy(use, 10, 20));
        assertFalse(times.occupy(use, 17, 22));
        var branch = new EquipmentTimeline(times);
        assertTrue(branch.occupy(EquipmentTimeline.Use.repair("hoe"), 20, 30));
        assertFalse(branch.occupy(use, 120, 121));
        assertTrue(times.occupy(new EquipmentTimeline.Use(List.of(item), true, OptionalLong.of(5)), 20, 30));
        assertFalse(times.occupy(use, 31, 35));
        assertTrue(times.occupy(use, 35, 40));
    }
}
