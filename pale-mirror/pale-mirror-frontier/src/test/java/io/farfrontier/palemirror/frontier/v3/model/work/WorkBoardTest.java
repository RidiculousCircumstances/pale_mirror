package io.farfrontier.palemirror.frontier.v3.model.work;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class WorkBoardTest {
    private static final WorkRules RULES = new WorkRules(1_000, 24_000, 16, 8, 4,
            new io.farfrontier.palemirror.frontier.v3.model.land.LandPlots.Rules(8, 1, 500, 250), 8, 160);
    private static final WorkOffer.Tool HOE = new WorkOffer.Tool("hoe", at(0));

    private static SurfaceAnchor at(int x) { return new SurfaceAnchor(new BlockPosition(x, 64, 0)); }
    private static WorkOffer field(String id, int x, int cells, int share) {
        return new WorkOffer(new SubjectId(id), ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, at(x), cells, share,
                Optional.of(HOE), OptionalLong.empty(), 0);
    }
    private static WorkOffer haul(String id, int x, OptionalLong neededBy) {
        return new WorkOffer(new SubjectId(id), ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, at(x), 8, 8, Optional.empty(), neededBy, 0);
    }
    private static WorkCandidate person(int number, int x, String held, WorkOffer.Urgency engaged) {
        return new WorkCandidate(new SubjectId("resident:" + number), at(x),
                Map.of(ResidentWorkKind.AGRICULTURE, 1, ResidentWorkKind.LOGISTICS, 1),
                Map.of(HumanCapability.AGRICULTURE, 50, HumanCapability.LOGISTICS, 50), Optional.ofNullable(held), Optional.ofNullable(engaged), 0.1);
    }
    private static Map<String, String> chosen(List<WorkOffer> offers, List<WorkCandidate> people, long tick) {
        var result = new TreeMap<String, String>();
        WorkBoard.assign(offers, people, tick, RULES).forEach(value -> result.put(value.resident().value(), value.offer().id().value()));
        return result;
    }

    @Test void aFarmerHoldingAHoeGoesToTheNextFieldInsteadOfAnEquallyUrgentNearbyLoad() {
        // The load lies ten blocks away and the next field nine; without a hoe the detour to the store costs more.
        var offers = List.of(field("field:2", 59, 20, 20), haul("haul:1", 40, OptionalLong.empty()));
        assertEquals(Map.of("resident:1", "field:2"), chosen(offers, List.of(person(1, 50, "hoe", null)), 10));
        assertEquals(Map.of("resident:1", "haul:1"), chosen(offers, List.of(person(1, 50, null, null)), 10));
    }

    @Test void urgentWorkGoesFirstEvenWhenItIsFarther() {
        var offers = List.of(field("field:1", 51, 20, 20), haul("haul:oven", 400, OptionalLong.of(900)));
        assertEquals(Map.of("resident:1", "haul:oven"), chosen(offers, List.of(person(1, 50, "hoe", null)), 10));
        assertEquals(Map.of("resident:1", "haul:oven"), chosen(offers, List.of(person(1, 50, "hoe", WorkOffer.Urgency.DUE)), 10));
    }

    @Test void aWorkingResidentIsNotMovedForWorkOfTheSameUrgencyNorWhileAFreeOneCanGo() {
        var due = haul("haul:1", 50, OptionalLong.of(100_000));
        assertEquals(Map.of(), chosen(List.of(due), List.of(person(1, 50, null, WorkOffer.Urgency.DUE)), 10));
        var urgent = haul("haul:1", 50, OptionalLong.of(900));
        assertEquals(Map.of("resident:2", "haul:1"),
                chosen(List.of(urgent), List.of(person(1, 50, null, WorkOffer.Urgency.STOCK), person(2, 300, null, null)), 10));
    }

    @Test void aShareIsReservedAndNobodyWalksToWorkThatIsAlreadyTaken() {
        var people = List.of(person(1, 0, null, null), person(2, 1, null, null), person(3, 2, null, null));
        var result = WorkBoard.assign(List.of(field("field:1", 30, 25, 20)), people, 10, RULES);
        assertEquals(List.of(20, 5), result.stream().map(WorkBoard.Assignment::portions).toList());
        assertEquals(2, result.stream().map(WorkBoard.Assignment::resident).distinct().count());
    }

    @Test void prioritiesDecideWithinOneUrgencyAndAMissingPriorityForbids() {
        var offers = List.of(field("field:1", 51, 5, 5), haul("haul:1", 300, OptionalLong.empty()));
        var skills = Map.of(HumanCapability.AGRICULTURE, 50, HumanCapability.LOGISTICS, 50);
        var carrier = new WorkCandidate(new SubjectId("resident:1"), at(50), Map.of(ResidentWorkKind.AGRICULTURE, 3, ResidentWorkKind.LOGISTICS, 1),
                skills, Optional.empty(), Optional.empty(), 0.1);
        assertEquals(Map.of("resident:1", "haul:1"), chosen(offers, List.of(carrier), 10));
        var farmer = new WorkCandidate(carrier.resident(), at(50), Map.of(ResidentWorkKind.AGRICULTURE, 3), skills, Optional.empty(), Optional.empty(), 0.1);
        assertEquals(Map.of("resident:1", "field:1"), chosen(offers, List.of(farmer), 10));
    }

    @Test void neglectedReserveWorkBecomesDue() {
        var old = field("field:old", 500, 4, 4);
        assertEquals(WorkOffer.Urgency.STOCK, old.urgency(23_999, RULES));
        assertEquals(WorkOffer.Urgency.DUE, old.urgency(24_000, RULES));
        assertEquals(WorkOffer.Urgency.URGENT, haul("haul:1", 0, OptionalLong.of(5)).urgency(10, RULES));
    }

    @Test void theChoiceDoesNotDependOnDeclarationOrder() {
        var offers = new ArrayList<>(List.of(field("field:1", 30, 40, 20), field("field:2", 30, 40, 20), haul("haul:1", 30, OptionalLong.empty())));
        var people = new ArrayList<>(List.of(person(1, 0, null, null), person(2, 0, null, null), person(3, 0, "hoe", null), person(4, 0, null, null)));
        var expected = chosen(offers, people, 10);
        assertEquals(4, expected.size());
        var random = new Random(140);
        for (int turn = 0; turn < 50; turn++) {
            Collections.shuffle(offers, random);
            Collections.shuffle(people, random);
            assertEquals(expected, chosen(offers, people, 10));
        }
    }
}
