package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ProductionChoiceJsonTest {
    private static ProductionPortfolioChoice.Alternative alternative() {
        var finite = new FiniteProductionCapacity(Map.of("tool:one", 20L),
                java.util.stream.IntStream.rangeClosed(1, 20).mapToObj(i -> new FiniteProductionCapacity.Limit(i, i)).toList());
        var raw = new SupplyPlanner.Process("source", "grain", 1, Map.of(), 0, Map.of(), 0, 1, 1, 20, 1,
                Map.of("worker", 50L), 1, List.of(), Optional.of(finite));
        var oven = new SupplyPlanner.Process("oven", "food", 1, Map.of("grain", 3), 1, Map.of("fuel", 100L), 0, 2, 2, 4, 2, Map.of("worker", 50L));
        var plan = new ProductionChainAllocation(List.of(raw, oven), Map.of("grain", 0L, "food", 0L, "fuel", 1L), Map.of(),
                Map.of("worker", 50L), Map.of(), Map.of("grain", 1L, "food", 1L, "fuel", 1L),
                Map.of("oven", new ProcessStock("station", Map.of(), Map.of(), 0))).costing(new Costing(1, Map.of()))
                .withLabourCalendar(Optional.of(LabourCalendar.at(new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule(24, List.of(
                        new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(0, 12, io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.WORK),
                        new io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Segment(12, 24, io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window.FREE))), 0)));
        var incumbent = plan.allocateAll(List.of(new Request("food", 1, 100, Set.of("oven"), 0)));
        var problem = plan.requiredPortfolio(List.of(new Request("food", 4, 100, Set.of("oven"), 0)), List.of())
                .withIncumbent(incumbent)
                .withPurchaseOptions(new ProductionPurchaseOptions(1000, List.of(new ProductionPurchaseOptions.Lot(
                        new SourcingMarket.Offer("buy:grain", "grain", 3, 1, 1, 2, 0), false))));
        var alternative = new ProductionPortfolioChoice.Alternative(problem, Map.of(), Map.of("food", 4L), 0, Map.of("food", 4L), List.of());
        return alternative;
    }
    private static Object input() {
        return ProductionPlanningEvidence.portfolioInput(alternative(), Map.of("food", 100L));
    }
    @Test void fullPrivateProblemRoundTripsAndReplaysActualChoice(@TempDir Path dir) throws Exception {
        var original = input(); var path = dir.resolve("input.json");
        ProductionChoiceJson.write(path, ProductionChoiceJson.MAX_BYTES, new ProductionChoiceJson.Input("PORTFOLIO", 12000, original));
        var restored = ProductionChoiceJson.read(path);
        var expected = ProductionPlanningEvidence.replay(original, 12000, 4096);
        var actual = ProductionPlanningEvidence.replay(restored.query(), restored.workLimit(), 4096);
        assertEquals(ProductionChoiceJson.semantic(expected), ProductionChoiceJson.semantic(actual));
        assertTrue(actual.complete());
        assertTrue(Files.readString(path).contains("incumbentFeasible"));
        assertTrue(Files.readString(path).contains("labourCapacity"));
    }
    @Test void sameCapturedPrefixBoundaryIsPreserved(@TempDir Path dir) throws Exception {
        var original = input(); var path = dir.resolve("input.json");
        ProductionChoiceJson.write(path, ProductionChoiceJson.MAX_BYTES, new ProductionChoiceJson.Input("PORTFOLIO", 12000, original));
        var restored = ProductionChoiceJson.read(path);
        assertEquals(ProductionChoiceJson.semantic(ProductionPlanningEvidence.replay(original, 12000, 1)),
                ProductionChoiceJson.semantic(ProductionPlanningEvidence.replay(restored.query(), 12000, 1)));
    }
    @Test void byteLimitRetainsPartialWithoutPublishingCompleteInput(@TempDir Path dir) {
        var path = dir.resolve("input.json");
        assertThrows(Exception.class, () -> ProductionChoiceJson.write(path, 100, new ProductionChoiceJson.Input("PORTFOLIO", 12000, input())));
        assertFalse(Files.exists(path)); assertTrue(Files.exists(Path.of(path + ".partial")));
    }
    private static ProductionPortfolioChoice.Result run(ProductionPlanningContinuation.EvidenceSink sink) {
        var alternative = alternative(); var continuation = new ProductionPlanningContinuation();
        if (sink != null) continuation.evidence(sink);
        Optional<ProductionPortfolioChoice.Result> result = Optional.empty();
        for (int visit = 0; visit < 128 && result.isEmpty(); visit++)
            result = continuation.advance(() -> ProductionPortfolioChoice.optimize(alternative, Map.of("food", 100L)));
        return result.orElseThrow();
    }
    @Test void observerFailureCannotChangeTheChoiceOrStrandItsContinuation() {
        var baseline = run(null);
        var observed = run(e -> { throw new IllegalArgumentException("diagnostic failure"); });
        assertEquals(ProductionChoiceJson.semantic(baseline), ProductionChoiceJson.semantic(observed));
    }
    @Test void actualContinuationExportsInputsTrialsAndStepMatchedResults(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        assertTrue(capture.claim(Map.of("world", "fixture", "capturedTick", 0)));
        capture.bind("calculation:one");
        var observations = new ArrayList<ProductionPlanningContinuation.Evidence>();
        var result = run(e -> { observations.add(e); capture.accept(e); });
        assertTrue(observations.stream().anyMatch(e -> e.phase().equals("TRIAL_INPUT")));
        assertFalse(capture.outcome("foreign", Map.of("accepted", true)));
        capture.proposal("calculation:one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next()));
        assertTrue(capture.outcome("calculation:one", Map.of("accepted", true)));
        var manifest = capture.finish("FIRST_OWNER_OUTCOME");
        assertEquals(true, manifest.get("complete"));
        assertEquals(true, ProductionChoiceReplay.replay(dir).get("matched"));
        var first = observations.stream().filter(e -> e.phase().equals("CHECKPOINT") && e.result() != null).findFirst()
                .orElseGet(() -> observations.stream().filter(e -> e.phase().equals("RESULT") && e.result() != null).findFirst().orElseThrow());
        var input = ProductionChoiceJson.read(dir.resolve("input-"+first.id()+".json"));
        var repeated = ProductionPlanningEvidence.replay(input.query(), input.workLimit(), first.step());
        assertEquals(ProductionChoiceJson.semantic(first.result()), ProductionChoiceJson.semantic(repeated.result()));
        long count;
        try (var files = Files.list(dir)) { count = files.count(); }
        capture.accept(first);
        try (var files = Files.list(dir)) {
            assertEquals(count, files.count(), "closed evidence cannot restart or append a late result");
        }
        assertTrue(result.commonWitness());
    }
    @Test void replayRejectsTamperedCompletePacket(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        capture.claim(Map.of("world", "fixture")); capture.bind("one");
        var result = run(capture);
        capture.proposal("one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next()));
        capture.outcome("one", Map.of("accepted", true)); capture.finish("FIRST_OWNER_OUTCOME");
        assertEquals(true, ProductionChoiceReplay.replay(dir).get("matched"));
        Files.writeString(dir.resolve("context.json"), "{} ");
        assertThrows(java.io.IOException.class, () -> ProductionChoiceReplay.replay(dir));
    }
    @Test void closingBeforeAnOwnerResultIsIncompleteAndCannotResume(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        assertTrue(capture.claim(Map.of("world", "fixture")));
        assertFalse(capture.claim(Map.of("world", "another")));
        capture.bind("one"); run(capture);
        assertEquals(false, capture.finish("DURATION_LIMIT").get("complete"));
        assertFalse(capture.outcome("one", Map.of("accepted", true)));
        assertThrows(java.io.IOException.class, () -> ProductionChoiceReplay.replay(dir));
    }
    @Test void ownerOutcomeWithoutTheChosenWitnessIsIncomplete(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        capture.claim(Map.of("world", "fixture")); capture.bind("one"); run(capture);
        capture.proposal("one", Map.of("materialQuery", "missing-witness"));
        capture.outcome("one", Map.of("accepted", true));
        assertEquals(false, capture.finish("FIRST_OWNER_OUTCOME").get("complete"));
        assertThrows(java.io.IOException.class, () -> ProductionChoiceReplay.replay(dir));
    }
    @Test void queueRefusalReleasesOnlyAnUnsubmittedClaim(@TempDir Path dir) {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        assertTrue(capture.claim(Map.of("attempt", 1)));
        capture.releaseUnsubmitted();
        assertTrue(capture.claim(Map.of("attempt", 2)));
        capture.bind("one"); capture.releaseUnsubmitted();
        assertFalse(capture.claim(Map.of("attempt", 3)));
    }
    @Test void earlyCloseStopsLateEconomicWritesWithoutFinalization(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        capture.claim(Map.of("world", "fixture")); capture.bind("one"); capture.close();
        run(capture);
        try (var files = Files.list(dir)) { assertEquals(0, files.count()); }
        assertEquals(false, capture.finish("EXPORT_FAILED").get("complete"));
    }
    @Test void partialContextAndManifestCannotExceedThePhysicalBudget(@TempDir Path dir) throws Exception {
        long limit = 384*1024;
        var capture = new ProductionChoiceCapture(dir, limit, Map.of("padding", "x".repeat(400*1024)));
        capture.claim(Map.of("world", "fixture")); capture.bind("one");
        var result = run(capture);
        capture.proposal("one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next()));
        capture.outcome("one", Map.of("accepted", true));
        assertEquals(false, capture.finish("FIRST_OWNER_OUTCOME").get("complete"));
        assertTrue(Files.exists(dir.resolve("context.json.partial")));
        try (var files = Files.list(dir)) {
            long total = files.mapToLong(path -> { try { return Files.size(path); } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); } }).sum();
            assertTrue(total <= limit);
        }
    }
    @Test void aStoppedGameClockCannotExtendTheChoiceRecordingDeadline(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024, Map.of(), System.nanoTime()-1);
        assertFalse(capture.claim(Map.of("world", "fixture")));
        run(capture);
        try (var files = Files.list(dir)) { assertEquals(0, files.count()); }
    }
    @Test void aLateMatchingReceiptCannotMakeAnExpiredPacketComplete(@TempDir Path dir) throws Exception {
        var clock = new java.util.concurrent.atomic.AtomicLong(0);
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024, Map.of(), 100, clock::get);
        capture.claim(Map.of("world", "fixture")); capture.bind("one");
        var result = run(capture);
        capture.proposal("one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next()));
        clock.set(100);
        assertFalse(capture.outcome("one", Map.of("accepted", true)));
        assertEquals(false, capture.finish("DURATION_LIMIT").get("complete"));
    }
    private record PrimitiveOptions(OptionalInt integer, OptionalLong large, OptionalDouble decimal) { }
    @Test void nativePrimitiveOptionalsRoundTripWithoutOpeningJdkModules(@TempDir Path dir) throws Exception {
        for (var value : List.of(new PrimitiveOptions(OptionalInt.of(17), OptionalLong.of(Long.MAX_VALUE), OptionalDouble.of(.5)),
                new PrimitiveOptions(OptionalInt.empty(), OptionalLong.empty(), OptionalDouble.empty()))) {
            String encoded = ProductionChoiceJson.JSON.toJson(value);
            assertEquals(value, ProductionChoiceJson.JSON.fromJson(encoded, PrimitiveOptions.class));
        }
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        capture.claim(Map.of("characteristics", OptionalInt.of(17))); capture.bind("one");
        var result = run(capture);
        capture.proposal("one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next()));
        capture.outcome("one", Map.of("accepted", true));
        assertEquals(true, capture.finish("FIRST_OWNER_OUTCOME").get("complete"));
    }
    @Test void nativeObjectContextSupportsRawGenericOptionals(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        // Same declared Map<String,Object> boundary as choiceContext; nested query contains real typed optionals.
        capture.claim(Map.of("priorPlan", Optional.of(input()), "absent", Optional.empty(), "primitive", OptionalInt.of(17)));
        capture.bind("one"); var result = run(capture);
        capture.proposal("one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next(),
                "current", Map.of("priorPlan", Optional.of(input()))));
        capture.outcome("one", Map.of("accepted", true));
        assertEquals(true, capture.finish("FIRST_OWNER_OUTCOME").get("complete"));
        assertTrue(Files.readString(dir.resolve("context.json")).contains("incumbentFeasible"));
        assertEquals(true, ProductionChoiceReplay.replay(dir).get("matched"));
    }
    private record EquipmentContext(Optional<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentChange> change) { }
    @Test void optionalInterfaceRetainsTheConcreteEquipmentOperation() {
        var world = new io.farfrontier.palemirror.frontier.v3.api.WorldId("world:context");
        var producer = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(world,
                io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1"));
        var target = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(world,
                io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.EXACT_CUSTODY,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("item:hoe"));
        var reservation = new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationId(producer,
                io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1);
        var operation = new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationId(producer,
                io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationId.Kind.EQUIPMENT_RELEASE, 2);
        var event = new io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentChange.Release(target, operation, reservation);
        var encoded = ProductionChoiceJson.JSON.toJsonTree(new EquipmentContext(Optional.of(event))).getAsJsonObject().getAsJsonObject("change");
        assertEquals("item:hoe", encoded.getAsJsonObject("target").getAsJsonObject("subject").get("value").getAsString());
        assertEquals("EQUIPMENT_RELEASE", encoded.getAsJsonObject("operation").get("kind").getAsString());
        assertEquals(1, encoded.getAsJsonObject("reservation").get("sequence").getAsInt());
    }
    @Test void aBrokenContextCannotEraseTheIndependentOwnerReceipt(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 4*1024*1024);
        capture.claim(Map.of("unsupported", java.time.Instant.EPOCH)); capture.bind("one");
        var result = run(capture);
        capture.proposal("one", Map.of("materialQuery", ProductionPlanningEvidence.selectedWitnessQueries(result).iterator().next()));
        capture.outcome("one", Map.of("accepted", true));
        assertEquals(false, capture.finish("FIRST_OWNER_OUTCOME").get("complete"));
        assertTrue(Files.exists(dir.resolve("context.json.partial")));
        assertTrue(Files.exists(dir.resolve("proposal.json")));
        assertTrue(Files.readString(dir.resolve("outcome.json")).contains("accepted"));
    }
    @Test void offlineComparisonIgnoresOnlyTypedSetIterationOrder() {
        var forward = Map.of("allowed", new LinkedHashSet<>(List.of("west", "main", "east")), "steps", List.of("first", "second"));
        var reverseSet = Map.of("allowed", new LinkedHashSet<>(List.of("east", "main", "west")), "steps", List.of("first", "second"));
        assertEquals(ProductionChoiceJson.semantic(forward), ProductionChoiceJson.semantic(reverseSet));
        assertNotEquals(ProductionChoiceJson.semantic(forward), ProductionChoiceJson.semantic(
                Map.of("allowed", new LinkedHashSet<>(List.of("east", "main", "west")), "steps", List.of("second", "first"))));
        assertNotEquals(ProductionChoiceJson.semantic(forward), ProductionChoiceJson.semantic(
                Map.of("allowed", new LinkedHashSet<>(List.of("east", "main", "foreign")), "steps", List.of("first", "second"))));
    }
    @Test void comparisonRetainsInputIdentitiesAndAllNonInvocationData() {
        String id = "11111111-1111-1111-1111-111111111111";
        assertNotEquals(ProductionChoiceJson.semantic(Map.of("query", id), Set.of(id)),
                ProductionChoiceJson.semantic(Map.of("query", "22222222-2222-2222-2222-222222222222"), Set.of(id)));
        assertNotEquals(ProductionChoiceJson.semantic(Map.of("query", Map.of("stock", 1))),
                ProductionChoiceJson.semantic(Map.of("query", Map.of("stock", 2))));
    }

    @Test void boundedSinkFailurePreservesResultAndMarksPacketIncomplete(@TempDir Path dir) throws Exception {
        var capture = new ProductionChoiceCapture(dir, 1024);
        capture.claim(Map.of("world", "fixture")); capture.bind("one");
        var observed = run(capture); var baseline = run(null);
        assertEquals(ProductionChoiceJson.semantic(baseline), ProductionChoiceJson.semantic(observed));
        capture.outcome("one", Map.of("accepted", true));
        assertEquals(false, capture.finish("FIRST_OWNER_OUTCOME").get("complete"));
        assertFalse(capture.status().get("failure").toString().isBlank());
        try (var files = Files.list(dir)) {
            long total = files.mapToLong(path -> { try { return Files.size(path); } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); } }).sum();
            assertTrue(total <= 1024, "partials and manifest share the declared physical byte bound");
        }
    }

}
