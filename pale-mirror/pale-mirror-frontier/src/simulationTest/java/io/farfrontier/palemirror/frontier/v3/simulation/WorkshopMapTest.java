package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopMapTest {
    @Test void admittedProductionPublishesOnlyItsMissingInputs() {
        var world = new WorkshopMap(0, false);
        assertTrue(MiningProductionRequests.read(world.stock, world.mine).isEmpty());
        var review = new WorkshopReview(world);
        var ticket = review.propose();
        assertTrue(review.allocation().workers(ResidentWorkKind.EXTRACTION).isEmpty());
        assertTrue(MiningProductionRequests.read(review.stock(), world.mine).isEmpty());
        review.publish(ticket);
        var accepted = review.stock();
        review.publish(ticket);
        review.acknowledge(ticket);
        review.acknowledge(ticket);
        assertSame(accepted, review.stock());
        assertEquals(1, review.economy().productionAdmitted());
        var requests = MiningProductionRequests.read(accepted, world.mine);
        assertEquals(1, requests.size());
        var selection = new MiningProductionRequests.Selection(accepted, world.mine);
        var available = selection.advance().orElseThrow();
        assertEquals(1, available.size());
        var candidate = available.getFirst();
        assertEquals(Set.of(new SubjectId("item:stone_pickaxe")), selection.quotedTools(candidate));
        var request = requests.getFirst();
        assertEquals("minecraft:cobblestone", request.witness().item());
        var status = MiningProductionRequests.progress(request, accepted, world.mine);
        assertEquals(1, status.remainingBatches());
        assertEquals(0, status.outputItems());
        assertTrue(world.mine.jobs().isEmpty());
        review.staff();
        assertEquals(1, review.economy().permissions().workers(ResidentWorkKind.EXTRACTION).size());
        assertTrue(new WorkshopMap(1, false).review().sourceRequests().isEmpty());
        assertTrue(new WorkshopMap(0, true).review().sourceRequests().isEmpty());
        assertTrue(new WorkshopMap(0, false, false).review().sourceRequests().isEmpty());
    }
}
