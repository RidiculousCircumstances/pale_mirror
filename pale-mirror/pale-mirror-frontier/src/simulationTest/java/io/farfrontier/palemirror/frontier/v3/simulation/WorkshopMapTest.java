package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.util.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopMapTest {
    private WorkshopReview twoBatchOrder(WorkshopMap map) {
        var review = new WorkshopReview(map);
        var opening = map.review();
        var quote = opening.sourceRequests().getFirst();
        assertEquals(1, quote.quantity());
        // An explicit two-batch stock order against the real two-target quote.
        // The normal repair of a single hoe only requests the first cut.
        var request = new SourceProductionRequest(quote.id(), quote.witness(), 2);
        var decision = new SettlementProductionPlan(opening.owner(), opening.sequence(), opening.stores(),
                opening.managedItems(), List.of(), Map.of(), List.of(), opening.supply(), Map.of(),
                List.of(), List.of(), List.of(), List.of(request));
        var order = review.publishDecision(decision, review.stock().revision());
        review.publish(order);
        review.acknowledge(order);
        review.staff();
        assertEquals(2, MiningProductionRequests.staffingTarget(review.stock(), map.mine, 2));
        return review;
    }

    @Test void twoPublishedFacesCannotDoubleReserveOnePickaxe() {
        var map = WorkshopMap.pairedQuarries(WorkshopMap.QuarryLayout.SHARED_PICK);
        try (var shift = new QuarryShift(map, twoBatchOrder(map))) {
            assertTrue(shift.offer());
            shift.admit();
            assertTrue(shift.tool().reservation().isPresent());
            assertEquals(1, new MiningProductionRequests.Selection(shift.ledger(), shift.state()).advance().orElseThrow().size());
            assertFalse(shift.offer());
            assertEquals(1, shift.state().jobs().size());
        }
    }

    @Test void separatePublishedFacesCanBothAdmitBeforeTheFirstJourney() {
        var map = WorkshopMap.pairedQuarries(WorkshopMap.QuarryLayout.SEPARATE_PICKS);
        var review = twoBatchOrder(map);
        try (var shift = new QuarryShift(map, review)) {
            assertTrue(shift.offer());
            var first = shift.job();
            assertTrue(shift.offer());
            var posted = shift.state().jobs();
            assertEquals(2, posted.size());
            assertEquals(first, posted.get(first.actor()));
            var other = posted.keySet().stream().filter(id -> !id.equals(first.actor())).findFirst().orElseThrow();
            shift.admit(other);
            shift.admit(first.actor());
            var jobs = shift.state().jobs();
            assertTrue(jobs.values().stream().allMatch(job -> job.phase() == MiningJob.Phase.TO_TOOL));
            assertEquals(2, jobs.values().stream().map(job -> job.work().orElseThrow().site()).distinct().count());
            assertEquals(2, jobs.values().stream().map(job -> job.toolClaim().target()).distinct().count());
            assertFalse(shift.offer());

            var clock = new TurnQueue(shift.now(), 4);
            var worn = new HashSet<SubjectId>();
            var began = new TreeMap<SubjectId, Long>();
            var finished = new TreeMap<SubjectId, Long>();
            class Dispatch {
                void post(SubjectId actor, long due) {
                    clock.post(due, TurnQueue.Lane.REVIEW, actor.value(), () -> {
                        var event = shift.advance(actor, due);
                        if (event.command().equals("LABOUR")) began.putIfAbsent(actor, event.tick());
                        if (event.command().equals("EXTRACT")) assertNull(finished.put(actor, event.tick()));
                        if (event.command().equals("WEAR")) assertTrue(worn.add(actor));
                        if (!event.phase().equals("RETIRED")) post(actor, event.wake());
                    });
                }
            }
            var dispatch = new Dispatch();
            jobs.keySet().forEach(actor -> dispatch.post(actor, shift.now()));
            long next = shift.now();
            while (clock.size() > 0) {
                long due = clock.due();
                assertTrue(due - shift.now() < 24000);
                if (due > next) clock.skipEmptyUntil(due);
                clock.closeTurn(due, 128);
                next = due + 1;
            }
            assertEquals(jobs.keySet(), began.keySet());
            assertEquals(jobs.keySet(), finished.keySet());
            assertTrue(Collections.max(began.values()) < Collections.min(finished.values()));
            assertEquals(jobs.keySet(), worn);
            assertEquals(2, shift.received());
            assertTrue(shift.state().jobs().isEmpty());
        }
    }

    @Test void theWorkforceKeepsEachResidentsActualOpeningProfile() {
        var map = new WorkshopMap(0, false);
        var home = map.world.settlements().getFirst();
        for (int index = 0; index < map.living.size(); index++) {
            var actor = home.residents().get(index);
            assertEquals(HumanPopulation.initialProfile(map.world, actor, index), map.living.get(index));
        }
    }

    @Test void yieldedOpeningCannotPublishTwiceOrAgainstAReplacedEconomy() {
        var world = new WorkshopMap(0, false);
        var owner = new WorkshopReview(world);
        var old = owner.opening();
        var opening = owner.stock();
        int attempts = 0;
        while (!old.advance()) {
            assertSame(old, owner.opening(), "duplicate wake must retain the existing request");
            assertTrue(owner.economy().production().isEmpty());
            assertSame(opening, owner.stock());
            assertTrue(++attempts < 256);
        }
        assertTrue(attempts > 1);
        owner.staff();
        var ready = owner.opening();
        assertNotSame(old, ready);
        assertTrue(owner.accept(old).isEmpty());
        assertTrue(owner.economy().production().isEmpty());
        assertSame(opening, owner.stock());
        while (!ready.advance()) assertTrue(ready.progress().visits() < 256);
        var request = owner.accept(ready).orElseThrow();
        assertTrue(owner.accept(old).isEmpty());
        assertTrue(owner.accept(ready).isEmpty());
        assertSame(opening, owner.stock());
        owner.publish(request);
        owner.acknowledge(request);
        assertEquals(1, owner.economy().productionAdmitted());
        assertEquals(1, MiningProductionRequests.read(owner.stock(), world.mine).size());
    }

    @Test void routeAndCustodyPrecedeTheActivityGrant() {
        var world = new WorkshopMap(0, false);
        var review = new WorkshopReview(world);
        var ticket = review.propose();
        review.publish(ticket);
        review.acknowledge(ticket);
        review.staff();
        try (var shift = new QuarryShift(world, review)) {
            assertTrue(shift.offer());
            var job = shift.state().jobs().values().iterator().next();
            assertEquals(MiningJob.Phase.ADMITTING, job.phase());
            assertTrue(job.work().orElseThrow().sourceUse().isPresent());
            assertFalse(shift.offer());
            shift.reopenMiningOwners();
            shift.admit();
            assertEquals(MiningJob.Phase.TO_TOOL, shift.job().phase());
            assertTrue(shift.tool().reservation().isPresent());
            long deadline = shift.startJourney();
            assertTrue(deadline > shift.now());
            shift.through(deadline - 1);
            var inFlight = shift.miningDigests();
            shift.reopenMiningOwners();
            assertEquals(inFlight, shift.miningDigests());
            assertFalse(shift.update());
            assertInstanceOf(InventoryCustody.ContainerSlot.class, shift.tool().item().custody());
            shift.through(deadline);
            assertTrue(shift.update());
            assertEquals(MiningJob.Phase.TAKE_TOOL, shift.job().phase());
            var transfer = shift.requestTool();
            assertFalse(shift.update());
            shift.transferTool(transfer);
            long generation = shift.tool().revision();
            shift.reopenMiningOwners();
            shift.transferTool(transfer);
            assertEquals(generation, shift.tool().revision());
            assertEquals(new InventoryCustody.Actor(shift.job().actor()), shift.tool().item().custody());
            assertTrue(shift.update());
            assertEquals(MiningJob.Phase.TO_FACE, shift.job().phase());
            long face = shift.startJourney();
            shift.through(face - 1);
            assertFalse(shift.update());
            shift.through(face);
            assertTrue(shift.update());
            var progress = shift.job().work().orElseThrow().progress();
            assertTrue(progress.running());
            shift.through(progress.activeUntilTick() - 1);
            assertFalse(shift.update());
            shift.through(progress.activeUntilTick());
            assertTrue(shift.update());
            assertTrue(shift.job().work().orElseThrow().progress().complete());
            assertTrue(shift.update());
            assertFalse(shift.update());
            shift.respondStock();
            assertTrue(shift.update());
            assertEquals(MiningJob.Phase.EFFECT, shift.job().phase());
            shift.confirmStock();
            shift.reopenMiningOwners();
            shift.confirmStock();
            shift.confirmCut();
            assertEquals(MiningJob.Phase.EFFECT, shift.job().phase());
            shift.confirmTool();
            shift.reopenMiningOwners();
            shift.confirmTool();
            shift.confirmCut();
            assertEquals(MiningJob.Phase.ACKNOWLEDGE, shift.job().phase());
            assertEquals(1, shift.tool().item().condition().damage());
            shift.reopenMiningOwners();
            var cargo = shift.ledger().resources().accounts().get(shift.job().cargoAccounts().getFirst());
            assertEquals(new ResourceCustody.Actor(shift.job().actor()), cargo.custody());
            assertEquals(1, cargo.lotQuantities().size());
            assertEquals(1, shift.ledger().resources().totalQuantity(world.home, "minecraft:cobblestone"));
            shift.acknowledgeCut();
            shift.respondStock();
            assertTrue(shift.update());
            assertTrue(shift.update());
            assertEquals(MiningJob.Phase.TO_STORE, shift.job().phase());
            long unload = shift.startJourney();
            shift.through(unload - 1);
            assertFalse(shift.update());
            assertEquals(cargo, shift.ledger().resources().accounts().get(cargo.id()));
            shift.through(unload);
            assertTrue(shift.update());
            assertTrue(shift.update());
            shift.respondStock();
            assertTrue(shift.update());
            assertInstanceOf(ResourceStockColdChange.Transfer.class, shift.job().stock().orElseThrow());
            shift.respondStock();
            shift.respondStock();
            assertFalse(shift.ledger().resources().accounts().containsKey(cargo.id()));
            var placed = shift.ledger().resources().accounts().get(ContainerResourceAccounts.id(new ResourceCustody.Container(world.warehouse)));
            assertEquals(1, placed.lotQuantities().get(cargo.lotQuantities().keySet().iterator().next()));
            assertTrue(shift.update());
            shift.respondStock();
            assertTrue(shift.update());
            assertTrue(shift.update());
            assertEquals(MiningJob.Phase.TO_RETURN_TOOL, shift.job().phase());
            shift.through(shift.startJourney());
            assertTrue(shift.update());
            var returned = shift.requestTool();
            shift.transferTool(returned);
            assertTrue(shift.update());
            assertTrue(shift.update());
            shift.respondTool();
            assertTrue(shift.update());
            assertTrue(shift.tool().reservation().isEmpty());
            assertInstanceOf(InventoryCustody.ContainerSlot.class, shift.tool().item().custody());
        }
    }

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
        try (var refused = new QuarryShift(world, review, Set.of(candidate.cell().workstation()))) {
            assertFalse(refused.offer());
            assertTrue(refused.state().jobs().isEmpty());
            assertSame(accepted, refused.ledger());
        }
        assertTrue(new WorkshopMap(1, false).review().sourceRequests().isEmpty());
        assertTrue(new WorkshopMap(0, true).review().sourceRequests().isEmpty());
        assertTrue(new WorkshopMap(0, false, false).review().sourceRequests().isEmpty());
    }


    @Test void ownerDrivenDeliveryHasARepeatableExclusiveBoundary(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("home.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop","rules":"frontier-v3-production-r15","seed":140,"startTick":0,"resident":0}
                """);
        var first = dir.resolve("first");
        var second = dir.resolve("second");
        for (var output : List.of(first, second)) {
            assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                    "--mode", "tick", "--ticks", "96000", "--out", output.toString()}, System.out, System.err));
        }
        assertEquals(-1, Files.mismatch(first.resolve("events.jsonl"), second.resolve("events.jsonl")));
        var events = Files.readAllLines(first.resolve("events.jsonl")).stream()
                .map(row -> com.google.gson.JsonParser.parseString(row).getAsJsonObject()).toList();
        var resolved = events.stream().filter(row -> row.has("discharged") && row.get("discharged").getAsBoolean())
                .findFirst().orElseThrow();
        assertTrue(resolved.get("discharged").getAsBoolean());
        var equipped = events.stream().filter(row -> row.has("readyToSelect") && row.get("readyToSelect").getAsBoolean())
                .findFirst().orElseThrow();
        var plot = events.stream().filter(row -> row.has("applied") && row.get("applied").getAsBoolean()).findFirst().orElseThrow();
        var sown = events.stream().filter(row -> row.has("applied") && row.get("applied").getAsBoolean()
                && row.get("crop").getAsString().equals("GROWING")).findFirst().orElseThrow();
        var returned = events.stream().filter(row -> row.has("stage") && row.get("stage").getAsString().equals("RETIRED"))
                .findFirst().orElseThrow();
        assertEquals(sown.get("toolId"), returned.get("toolId"));
        assertFalse(returned.get("reserved").getAsBoolean());
        assertFalse(returned.get("held").getAsBoolean());
        assertTrue(returned.get("tick").getAsLong() > sown.get("tick").getAsLong());
        var ripe = events.getLast();
        assertEquals("MATURE", ripe.get("crop").getAsString());
        assertEquals("CROP_AGE", ripe.get("action").getAsString());
        assertTrue(ripe.get("tick").getAsLong() > returned.get("tick").getAsLong());
        var noLastStage = dir.resolve("unripe");
        assertEquals(5, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", ripe.get("tick").getAsString(), "--out", noLastStage.toString()}, System.out, System.err));
        var unripe = com.google.gson.JsonParser.parseString(Files.readAllLines(noLastStage.resolve("events.jsonl")).getLast()).getAsJsonObject();
        assertEquals("GROWING", unripe.get("crop").getAsString());
        assertEquals(ripe.get("tick"), unripe.get("wake"));
        assertEquals("ABSENT", plot.get("crop").getAsString());
        assertEquals("GROWING", sown.get("crop").getAsString());
        assertEquals(plot.get("toolId"), sown.get("toolId"));
        assertEquals(plot.get("damage"), sown.get("damage"));
        assertTrue(sown.get("tick").getAsLong() > plot.get("tick").getAsLong());
        assertEquals(2, events.stream().filter(row -> row.has("action")
                && row.get("action").getAsString().equals("DETACHED_ACK")).count());
        assertTrue(plot.get("applied").getAsBoolean());
        assertEquals("FARMLAND", plot.get("soil").getAsString());
        assertEquals(66, plot.get("damage").getAsInt());
        assertEquals(equipped.get("toolId"), plot.get("toolId"));
        var input = events.stream().filter(row -> row.has("action") && row.get("action").getAsString().equals("FIELD_LABOUR"))
                .findFirst().orElseThrow();
        assertEquals("DIRT", input.get("soil").getAsString());
        assertTrue(input.get("tick").getAsLong() > equipped.get("tick").getAsLong());
        assertEquals(input.get("wake"), plot.get("tick"));
        assertTrue(equipped.get("readyToSelect").getAsBoolean());
        assertTrue(equipped.get("held").getAsBoolean());
        assertTrue(equipped.get("reserved").getAsBoolean());
        assertEquals(resolved.get("maintenanceId").getAsString(), equipped.get("toolId").getAsString());
        assertEquals(resolved.get("damage"), equipped.get("damage"));
        assertTrue(equipped.get("tick").getAsLong() > resolved.get("tick").getAsLong());
        assertEquals(130, resolved.get("initialDamage").getAsInt());
        assertEquals(65, resolved.get("damage").getAsInt());
        var started = events.stream().filter(row -> row.has("action") && row.get("action").getAsString().equals("ATTENDED_START"))
                .findFirst().orElseThrow();
        var prepared = events.stream().filter(row -> row.has("fenced") && row.get("fenced").getAsBoolean()).findFirst().orElseThrow();
        assertTrue(prepared.get("tick").getAsLong() > started.get("tick").getAsLong());
        assertEquals(1, prepared.get("raw").getAsInt());
        assertEquals(130, prepared.get("damage").getAsInt());
        assertEquals(started.get("maintenanceId"), resolved.get("maintenanceId"));
        for (var point : events) if (point.has("maintenanceId") && point.get("damage").getAsInt() < 130)
            assertEquals(0, point.get("raw").getAsInt());
        assertEquals(0, resolved.get("raw").getAsInt());
        assertFalse(resolved.get("reserved").getAsBoolean());
        assertEquals(1, events.stream().filter(row -> row.has("action")
                && row.get("action").getAsString().equals("STATION_STOCK_USE")).count());
        var transports = events.stream().filter(row -> row.has("action"))
                .filter(row -> Set.of("RESOURCE_TRANSFER", "EXACT_CUSTODY").contains(row.get("action").getAsString())).toList();
        var pickup = transports.getFirst();
        assertEquals(1, pickup.get("carrying").getAsInt());
        assertEquals(0, pickup.get("atPort").getAsInt());
        var stoneAtForge = transports.get(1);
        assertEquals(0, stoneAtForge.get("carrying").getAsInt());
        assertEquals(1, stoneAtForge.get("atPort").getAsInt());
        var toolInPocket = transports.stream().filter(row -> row.get("action").getAsString().equals("EXACT_CUSTODY")
                && row.get("carrying").getAsInt() == 1).findFirst().orElseThrow();
        assertTrue(stoneAtForge.get("tick").getAsLong() > pickup.get("tick").getAsLong());
        assertTrue(toolInPocket.get("tick").getAsLong() >= stoneAtForge.get("tick").getAsLong());
        assertEquals(1, transports.getLast().get("atPort").getAsInt());
        assertTrue(transports.getLast().get("tick").getAsLong() > toolInPocket.get("tick").getAsLong());
        var deliveriesClosed = events.stream().filter(point -> point.has("phase")
                && point.get("phase").getAsString().equals("RELEASED")).toList();
        assertEquals(3, deliveriesClosed.size());
        assertTrue(deliveriesClosed.get(1).get("tick").getAsLong() <= started.get("tick").getAsLong());
        assertTrue(deliveriesClosed.getLast().get("tick").getAsLong() > resolved.get("tick").getAsLong());
        int replanned = java.util.stream.IntStream.range(0, events.size())
                .filter(i -> events.get(i).has("command") && events.get(i).get("command").getAsString().equals("REVIEW_STOCK"))
                .findFirst().orElseThrow();
        var summary = events.get(replanned);
        assertEquals(0, summary.get("sources").getAsInt());
        var receipt = events.get(replanned - 2);
        var deliveries = events.get(replanned - 1);
        assertFalse(deliveries.get("requests").getAsJsonArray().isEmpty(), deliveries::toString);
        assertFalse(deliveries.get("courier").getAsString().isBlank(), deliveries::toString);
        assertEquals("RETIRED", receipt.get("phase").getAsString());
        assertEquals(1, receipt.get("warehouse").getAsInt());
        assertEquals(0, receipt.get("cargo").getAsInt());
        assertEquals(1, receipt.get("wear").getAsInt());
        var tick = events.stream().filter(row -> row.has("warehouse") && row.get("warehouse").getAsInt() > 0)
                .findFirst().orElseThrow().get("tick").getAsString();
        var beforeEffect = dir.resolve("before-effect");
        assertEquals(5, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", plot.get("tick").getAsString(), "--out", beforeEffect.toString()}, System.out, System.err));
        var boundary = com.google.gson.JsonParser.parseString(Files.readAllLines(beforeEffect.resolve("events.jsonl")).getLast())
                .getAsJsonObject();
        assertEquals("DIRT", boundary.get("soil").getAsString());
        assertEquals(equipped.get("damage"), boundary.get("damage"));
        assertEquals(plot.get("tick"), boundary.get("wake"));
        var limited = dir.resolve("limited");
        assertEquals(5, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", tick, "--out", limited.toString()}, System.out, System.err));
        var state = com.google.gson.JsonParser.parseString(Files.readString(limited.resolve("manifest.json"))).getAsJsonObject();
        assertEquals(0, state.get("receipts").getAsInt());
        assertEquals("WINDOW_ENDED", state.get("status").getAsString());
    }

    @Test void stationInputsHaveAStableOwnerOrder() {
        var map = new WorkshopMap(0, false);
        var plan = new WorkshopReview(map);
        var proposal = plan.propose();
        plan.publish(proposal);
        plan.acknowledge(proposal);
        plan.staff();
        try (var shift = new QuarryShift(map, plan)) {
            assertTrue(shift.offer());
            long wake = shift.wake();
            for (int step = 0; step < 256; step++) {
                var reading = shift.advance(wake);
                if (reading.phase().equals("RETIRED")) break;
                wake = reading.wake();
            }
            assertTrue(shift.state().jobs().isEmpty());
            var result = shift.resupply();
            var initial = result.needs().getFirst();
            var peer = new CargoDeliveryNeed(initial.requester(), new SubjectId("work:a"), initial.route(),
                    initial.payload(), initial.priority(), initial.timing(), initial.obligation());
            var a = new QuarryShift.StationDispatch(result.economy(), result.stock(), result.stations(), List.of(initial, peer));
            var b = new QuarryShift.StationDispatch(result.economy(), result.stock(), result.stations(), List.of(peer, initial));
            assertEquals(2, a.needs().size());
            assertEquals(a.needs(), b.needs());
        }
    }

    @Test void fieldClockUsesTheSameProfileAsTheWorkshop(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("plain.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-plain","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var result = dir.resolve("probe");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", "96000", "--out", result.toString()}, System.out, System.err));
        var manifest = com.google.gson.JsonParser.parseString(Files.readString(result.resolve("manifest.json"))).getAsJsonObject();
        assertEquals(manifest.get("policy"), manifest.getAsJsonObject("scenario").get("rules"));
        assertEquals("MATURE", manifest.get("status").getAsString());
        var observed = Files.readAllLines(result.resolve("events.jsonl")).stream()
                .map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject()).toList();
        var hungry = observed.stream().filter(row -> row.has("nutrition")).toList();
        assertEquals(6, hungry.size());
        assertEquals(6, hungry.stream().map(row -> row.get("resident").getAsString()).distinct().count());
        for (int index = 0; index < hungry.size(); index++) {
            var notice = hungry.get(index);
            assertEquals(hungry.getFirst().get("revision").getAsLong() + index, notice.get("revision").getAsLong());
            assertTrue(notice.get("revision").getAsLong() > 1, "forge and nutrition share one owner history");
            assertEquals(0, notice.get("meals").getAsLong());
            assertEquals("HUNGRY", notice.getAsJsonObject("nutrition").get("status").getAsString());
            assertEquals(notice.get("tick"), notice.getAsJsonObject("nutrition").get("lastEvaluatedTick"));
            assertTrue(notice.get("nextThreshold").getAsLong() > notice.get("tick").getAsLong());
        }
        var last = observed.get(observed.size() - 2);
        var feed = observed.getLast();
        assertEquals(last.get("tick"), feed.get("tick"));
        assertTrue(feed.get("missingBread").getAsLong() > 0);
        assertEquals(1, feed.get("workSources").getAsInt());
        assertEquals(0, feed.get("claimedSources").getAsInt());
        assertFalse(feed.get("harvestAdmitted").getAsBoolean());
        assertTrue(feed.getAsJsonArray("tasks").toString().contains("pale_mirror:bread"));
        assertEquals("MATURE", last.get("crop").getAsString());
        assertEquals("RETIRED", last.get("stage").getAsString());
    }

    @Test void emptyTimberStoresDoNotBecomeFuelOnDiscovery(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("timber.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-timber","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var out = dir.resolve("result");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", "96000", "--out", out.toString()}, System.out, System.err));
        var report = com.google.gson.JsonParser.parseString(Files.readString(out.resolve("manifest.json"))).getAsJsonObject();
        assertEquals(0, report.get("openingBoards").getAsInt());
        assertEquals(0, report.get("openingGrain").getAsInt());
        assertTrue(report.getAsJsonArray("openingLots").isEmpty());
        assertEquals(WorkshopGrove.HEIGHT, report.get("standingLogs").getAsInt());
        var reads = Files.readAllLines(out.resolve("events.jsonl")).stream()
                .map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject()).toList();
        var quote = reads.stream().filter(row -> row.has("timberAdmitted")).findFirst().orElseThrow();
        assertTrue(quote.get("timberProcesses").getAsInt() > 0);
        assertTrue(quote.get("timberAdmitted").getAsLong() > 0);
        assertTrue(quote.get("timberAdmitted").getAsLong() <= report.get("standingLogs").getAsInt());
        assertFalse(quote.get("tasks").toString().contains("pale_mirror:bread"));
        var timberSteps = reads.stream().filter(row -> row.has("removed")).toList();
        var labour = timberSteps.stream().filter(row -> row.get("action").getAsString().equals("TIMBER_LABOUR"))
                .findFirst().orElseThrow();
        var paid = reads.stream().filter(row -> row.has("timberAdmitted")
                && row.get("tick").getAsLong() < labour.get("tick").getAsLong()).toList().getLast();
        long demand = paid.get("timberAdmitted").getAsLong();
        var removed = timberSteps.stream().filter(row -> row.get("action").getAsString().equals("LOG_REMOVED")).toList();
        assertTrue(demand > 0 && demand <= removed.size());
        assertEquals(WorkshopGrove.HEIGHT, removed.size(), "a wanted tree is cut whole");
        assertEquals(labour.get("wake"), removed.getFirst().get("tick"));
        for (int position = 0; position < removed.size(); position++) {
            var cut = removed.get(position);
            assertEquals(position + 1, cut.get("removed").getAsInt());
            assertEquals(WorkshopGrove.HEIGHT, cut.get("standing").getAsInt() + cut.get("removed").getAsInt());
            assertEquals(position + 1, cut.get("wear").getAsInt());
            assertEquals(position + 1, cut.get("heldLogs").getAsInt());
            assertEquals(0, cut.get("storedLogs").getAsInt());
        }
        var handback = timberSteps.getLast();
        assertEquals(removed.size(), handback.get("storedLogs").getAsInt());
        assertEquals(0, handback.get("heldLogs").getAsInt());
        assertFalse(handback.get("reserved").getAsBoolean());
        assertTrue(handback.get("tick").getAsLong() > removed.getLast().get("tick").getAsLong());
        var after = reads.stream().filter(row -> row.has("timberAdmitted")
                && row.get("tick").getAsLong() == handback.get("tick").getAsLong()).findFirst().orElseThrow();
        assertEquals(0, after.get("timberAdmitted").getAsLong());
        assertTrue(after.get("tasks").toString().contains("pale_mirror:bread"));
        var last = reads.getLast();
        assertTrue(last.get("closed").getAsBoolean());
        assertEquals(1, last.get("meals").getAsInt());
        assertEquals(0, last.get("carriedBread").getAsInt());
        assertEquals(0, last.get("breadInStore").getAsInt());
        assertTrue(last.get("tick").getAsLong() > handback.get("tick").getAsLong());
    }

    @Test void retainedFieldOwnerReopensAndConsumesSeparateCharges(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        assertRepeatedMeal(dir, "workshop-cycle");
    }

    @Test void firstSawingBatchRemainsRealFuelAcrossAColdRestartOfTheOven(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        assertRepeatedMeal(dir, "workshop-carpentry");
    }

    @Test void fifthCropCanUseBoardsPreparedBeforeTheReturnFromTheField(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("extended.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var output = dir.resolve("extended");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", "245000", "--out", output.toString()}, System.out, System.err));
        var commands = Files.readAllLines(output.resolve("events.jsonl")).stream()
                .map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject())
                .filter(row -> row.has("command")).toList();
        var crops = commands.stream().filter(row -> row.get("command").getAsString().equals("CROP_STATION_REVIEW")).toList();
        assertEquals(5, crops.size());
        var fifth = crops.getLast();
        assertTrue(fifth.get("requests").toString().contains("minecraft:wheat"));
        var followup = commands.stream().filter(row -> row.get("tick").getAsLong() > fifth.get("tick").getAsLong())
                .filter(row -> row.has("storedBoards")).toList();
        assertEquals(4, followup.getFirst().get("storedBoards").getAsInt());
        assertEquals(1, followup.getLast().get("storedBread").getAsInt());
        assertTrue(commands.stream().anyMatch(row -> row.has("visits") && row.get("visits").getAsInt() == 5));
    }

    @Test void groupedVisitsChangeOnlyDispatchInTheSingleOpening(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = Files.writeString(dir.resolve("input.json"), """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var individual = dir.resolve("one");
        var grouped = dir.resolve("eight");
        for (var folder : List.of(individual, grouped))
            assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                    "--ticks", "1100", "--opening-visits", folder == individual ? "1" : "8",
                    "--out", folder.toString()}, System.out, System.err));
        var trace = new ArrayList<List<com.google.gson.JsonObject>>();
        for (var file : List.of("decisions.jsonl", "events.jsonl")) {
            trace.clear();
            for (var folder : List.of(individual, grouped)) {
                try (var rows = Files.lines(folder.resolve(file))) {
                    trace.add(rows.map(value -> com.google.gson.JsonParser.parseString(value).getAsJsonObject()).toList());
                }
            }
            assertNotEquals(trace.getFirst(), trace.getLast());
            for (var rows : trace) rows.forEach(row -> row.remove("dispatch"));
            assertEquals(trace.getFirst(), trace.getLast());
        }
        for (var file : List.of("daily.csv", "flows.csv", "stock-receipts.jsonl", "tools.csv"))
            assertEquals(-1, Files.mismatch(individual.resolve(file), grouped.resolve(file)), file);
        var explanation = new java.io.ByteArrayOutputStream();
        assertEquals(0, SimulationMain.execute(new String[]{"compare", "--policy", "economy",
                "--left", individual.toString(), "--right", grouped.toString()},
                new java.io.PrintStream(explanation), System.err));
        var result = com.google.gson.JsonParser.parseString(explanation.toString()).getAsJsonObject();
        assertEquals("DIFFER", result.get("publicationComparison").getAsString());
        assertEquals("planning", result.get("category").getAsString());
        assertEquals("economy", result.getAsJsonObject("firstBoundary").get("owner").getAsString());
        assertEquals(0, result.getAsJsonObject("firstBoundary").get("tick").getAsLong());
        assertEquals(result.getAsJsonObject("left").get("windows"), result.getAsJsonObject("right").get("windows"));
        var saved = grouped.resolve("checkpoints/tick-1100");
        assertEquals(8, RunCheckpoint.read(saved).openingVisits());
        assertEquals(2, SimulationMain.execute(new String[]{"resume", "--checkpoint", saved.toString(),
                "--ticks", "1", "--opening-visits", "1", "--out", dir.resolve("mismatch").toString()}, System.out, System.err));
        assertFalse(Files.exists(dir.resolve("mismatch")));
        var recovered = dir.resolve("recovered");
        assertEquals(0, SimulationMain.execute(new String[]{"resume", "--checkpoint", saved.toString(),
                "--ticks", "1", "--out", recovered.toString()}, System.out, System.err));
        assertEquals(8, RunCheckpoint.read(recovered.resolve("checkpoints/tick-1101")).openingVisits());
    }

    @Test void latestPointsOnlyToCommittedPrefixesAndEventCannotSkipARequestedBoundary(
            @org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        var input = Files.writeString(root.resolve("city.json"), """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var full = root.resolve("uninterrupted");
        var segmented = root.resolve("observed");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", input.toString(),
                "--ticks", "73001", "--checkpoint-every", "20000", "--mode", "event", "--out", segmented.toString()},
                System.out, System.err));
        var parent = segmented.resolve("checkpoints");
        for (long date : List.of(20000L, 40000L, 60000L, 73001L))
            assertEquals(date, RunCheckpoint.read(parent.resolve("tick-" + date)).tick());
        assertEquals(parent.resolve("tick-73001"), RunCheckpoint.resolve(parent));
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", input.toString(),
                "--ticks", "73002", "--out", full.toString()}, System.out, System.err));
        var recovered = root.resolve("resumed");
        assertEquals(0, SimulationMain.execute(new String[]{"resume", "--checkpoint", parent.toString(),
                "--ticks", "1", "--out", recovered.toString()}, System.out, System.err));
        assertEquals(0, SimulationMain.execute(new String[]{"compare", "--left", full.toString(),
                "--right", recovered.toString(), "--policy", "exact"}, System.out, System.err));
        var pointer = parent.resolve("latest.json");
        var data = Files.readString(pointer);
        Files.writeString(pointer, data.replace("tick-73001", "tick-60000"));
        assertThrows(IllegalArgumentException.class, () -> RunCheckpoint.resolve(parent));
        Files.writeString(pointer, data.replace("tick-73001", "../outside"));
        assertThrows(IllegalArgumentException.class, () -> RunCheckpoint.resolve(parent));
        assertEquals(2, SimulationMain.execute(new String[]{"run", "--scenario", input.toString(),
                "--ticks", "100000", "--checkpoint-every", "1", "--out", root.resolve("many").toString()},
                System.out, System.err));
        assertFalse(Files.exists(root.resolve("many")));
    }

    @Test void resumeChecksPendingMovementBeforeContinuingInTheMiddleOfADay(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("resume.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var partial = dir.resolve("partial");
        var whole = dir.resolve("reference");
        var continued = dir.resolve("continued");
        var boundary = partial.resolve("checkpoints/tick-199");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--ticks", "199", "--out", partial.toString()}, System.out, System.err));
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--ticks", "1000", "--out", whole.toString()}, System.out, System.err));
        assertEquals(0, SimulationMain.execute(new String[]{"resume", "--checkpoint", boundary.toString(),
                "--ticks", "801", "--out", continued.toString()}, System.out, System.err));
        for (var relative : List.of("events.jsonl", "decisions.jsonl", "daily.csv", "stock-receipts.jsonl", "flows.csv", "tools.csv", "checkpoints/tick-1000/checkpoint.json"))
            assertEquals(-1L, Files.mismatch(whole.resolve(relative), continued.resolve(relative)), relative);
        var header = boundary.resolve("checkpoint.json");
        var state = RunCheckpoint.read(boundary);
        assertFalse(state.frontier().pending().isEmpty());
        assertEquals(Set.of("extraction", "stock", "body", "authority", "tool"), state.miningOwners().keySet());
        Files.writeString(header, Files.readString(header).replace("\"pending\":[", "\"pending\":[null,"));
        assertEquals(2, SimulationMain.execute(new String[]{"resume", "--checkpoint", boundary.toString(),
                "--ticks", "801", "--out", dir.resolve("bad").toString()}, System.out, System.err));
        assertFalse(Files.exists(dir.resolve("bad/events.jsonl")));
    }

    @Test void projectedRestIncludesDayAndFoodEdgesAndDoesNotMoveACommand(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var input = dir.resolve("calendar.json");
        Files.writeString(input, """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        long proposal = 0;
        for (var mode : List.of("tick", "shadow", "event")) {
            var output = dir.resolve(mode);
            assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", input.toString(),
                    "--mode", mode, "--ticks", "50001", "--out", output.toString()}, System.out, System.err));
            var counts = com.google.gson.JsonParser.parseString(Files.readString(output.resolve("performance.json"))).getAsJsonObject();
            if (mode.equals("shadow")) {
                proposal = counts.get("candidateTicks").getAsLong();
                assertTrue(proposal > 3000);
            }
            assertEquals(mode.equals("event") ? proposal : 0L, counts.get("skippedTicks").getAsLong());
            for (var file : List.of("daily.csv", "events.jsonl", "checkpoints/tick-50001/checkpoint.json"))
                assertEquals(-1L, Files.mismatch(dir.resolve("tick").resolve(file), output.resolve(file)), mode + " " + file);
        }
    }

    @Test void exactComparisonNamesTheFirstDifferentTransfer(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("input.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var left = dir.resolve("original");
        var right = dir.resolve("copy");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--ticks", "1000", "--out", left.toString()}, System.out, System.err));
        try (var files = Files.walk(left)) {
            for (var file : files.toList()) Files.copy(file, right.resolve(left.relativize(file)));
        }
        var args = new String[]{"compare", "--policy", "exact", "--left", left.toString(), "--right", right.toString()};
        assertEquals(0, SimulationMain.execute(args, System.out, System.err));
        var file = right.resolve("events.jsonl");
        var rows = Files.readAllLines(file);
        var firstPublication = com.google.gson.JsonParser.parseString(rows.getFirst()).getAsJsonObject();
        var dispatch = firstPublication.getAsJsonObject("dispatch");
        assertEquals("economy", dispatch.get("endpoint").getAsString());
        var decisions = Files.readAllLines(left.resolve("decisions.jsonl"));
        assertTrue(decisions.size() > 2);
        long previous = 0;
        for (int visit = 0; visit < decisions.size(); visit++) {
            var entry = com.google.gson.JsonParser.parseString(decisions.get(visit)).getAsJsonObject();
            var slice = entry.getAsJsonObject("dispatch");
            assertEquals(0, slice.get("tick").getAsLong());
            assertEquals(previous, slice.get("parent").getAsLong());
            assertEquals(visit + 1, entry.getAsJsonObject("progress").get("visits").getAsInt());
            assertEquals(visit + 1 == decisions.size() ? "SUBMITTED" : "YIELDED", entry.get("outcome").getAsString());
            previous = slice.get("sequence").getAsLong();
        }
        assertEquals(previous, dispatch.get("sequence").getAsLong());
        var admitted = com.google.gson.JsonParser.parseString(rows.get(1)).getAsJsonObject().getAsJsonObject("dispatch");
        assertEquals("warehouse", admitted.get("endpoint").getAsString());
        assertEquals(dispatch.get("turn").getAsInt() + 1, admitted.get("turn").getAsInt());
        assertEquals(dispatch.get("sequence"), admitted.get("parent"));
        rows.remove(2);
        Files.write(file, rows);
        // A later planning error must not hide an earlier missing dispatch
        // merely because the decision file was compared first.
        var second = new ArrayList<>(decisions);
        second.add("{\"dispatch\":{\"tick\":800,\"turn\":0,\"lane\":\"REVIEW\",\"endpoint\":\"economy\",\"sequence\":402,\"parent\":400}}");
        Files.write(right.resolve("decisions.jsonl"), second);
        var buffer = new java.io.ByteArrayOutputStream();
        assertEquals(6, SimulationMain.execute(args, new java.io.PrintStream(buffer), System.err));
        var report = com.google.gson.JsonParser.parseString(buffer.toString()).getAsJsonObject();
        var first = report.getAsJsonArray("differences").get(0).getAsJsonObject();
        assertFalse(report.has("throughExclusive"));
        assertEquals("publication", report.get("category").getAsString());
        assertEquals(2, report.get("commonRowsInFile").getAsLong());
        assertEquals(rows.get(1), first.get("previousCommon").getAsString());
        assertEquals(3, first.get("row").getAsLong());
        assertEquals("events.jsonl", first.get("file").getAsString());
        var boundary = report.getAsJsonObject("firstBoundary");
        assertEquals(0, boundary.get("tick").getAsLong());
        assertEquals("mine", boundary.get("owner").getAsString());
        var absent = com.google.gson.JsonParser.parseString(first.get("left").getAsString()).getAsJsonObject();
        assertEquals(absent.get("command"), boundary.get("action"));
        assertEquals(absent.getAsJsonObject("dispatch").get("sequence"), boundary.get("sequence"));

        // Keep only a one-tick delay. The earlier witness of the two rows
        // supplies the missed date even when the delayed trace is on the left.
        Files.write(right.resolve("decisions.jsonl"), decisions);
        var original = Files.readAllLines(left.resolve("events.jsonl"));
        int arrival = java.util.stream.IntStream.range(0, original.size())
                .filter(index -> original.get(index).contains("\"command\":\"REVIEW\"")
                        && original.get(index).contains("\"phase\":\"TAKE_TOOL\""))
                .findFirst().orElseThrow();
        var point = com.google.gson.JsonParser.parseString(original.get(arrival)).getAsJsonObject();
        var due = point.get("tick").getAsLong();
        point.addProperty("tick", due + 1);
        point.getAsJsonObject("dispatch").addProperty("tick", due + 1);
        original.set(arrival, point.toString());
        Files.write(file, original);
        buffer.reset();
        assertEquals(6, SimulationMain.execute(new String[]{"compare", "--policy", "exact", "--left", right.toString(),
                "--right", left.toString()}, new java.io.PrintStream(buffer), System.err));
        var delay = com.google.gson.JsonParser.parseString(buffer.toString()).getAsJsonObject().getAsJsonObject("firstBoundary");
        assertEquals(due, delay.get("tick").getAsLong());
        assertEquals("REVIEW", delay.get("action").getAsString());
        assertEquals("mine", delay.get("owner").getAsString());
    }

    @Test void aShortLastDayCarriesOnlyItsObservedResidentTime(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var census = dir.resolve("weights.csv");
        var full = "home,1,0,24000,6,144000,0,0,0,0,0,0,0,2,0,0,0,0,0,0,144000,4,1200,0,0\n";
        var last = "home,2,24000,24001,6,6,1,6,6,1,1,1,1,0,0,0,0,0,0,2,3,1,0,130,2\n";
        Files.writeString(census, WorkshopDays.HEADER + full + last);
        var span = EconomicWindow.summarize(census, 24001, 24000).getLast();
        assertEquals(6d / 144006, span.hungryShare());
        assertEquals(2, span.meals());
        assertEquals(5, span.loavesReleased());
        assertEquals(0, span.satietyAtClose());
        assertEquals(130, span.starvationAtClose());
        assertEquals(2, span.affectedAtClose());
        Files.writeString(census, WorkshopDays.HEADER + full + last.replace("130,2", "130,0"));
        assertThrows(IllegalArgumentException.class, () -> EconomicWindow.summarize(census, 24001, 24000));
        assertEquals(1, span.grantedTicks());
        assertEquals(2, span.handoffTicks());
        assertEquals(144003, span.unassignedTicks());
        Files.writeString(census, WorkshopDays.HEADER + full + last.replace(",2,3", ",2,4"));
        assertThrows(IllegalArgumentException.class, () -> EconomicWindow.summarize(census, 24001, 24000));
        Files.writeString(census, WorkshopDays.HEADER + last);
        assertThrows(IllegalArgumentException.class, () -> EconomicWindow.summarize(census, 24001, 24000));
        Files.writeString(census, WorkshopDays.HEADER + full.replace("144000", "143999"));
        assertThrows(IllegalArgumentException.class, () -> EconomicWindow.summarize(census, 24000, 24000));
    }

    @Test void foodAddsBreadAsAConsumerOfTheInitialFieldTool() {
        var world = AuthoredTerrain.plain(FrontierRulesets.installed("frontier-v3-natural-twelve-r43"), true);
        var map = new WorkshopMap(world, 0, false, true, true, 3, true, true);
        var farm = map.openingField.orElseThrow();
        assertTrue(farm.jobs().isEmpty());
        var food = HouseholdFoodDemand.calculate(map.rules, map.living, map.activity, map.stock, 0);
        var crops = OwnedCropDemand.read(map.rules, food, Map.of());
        var empty = CultivationOwnerState.fresh(map.registration, map.home);
        assertTrue(map.fieldDemand(empty, map.economy, crops).equipmentNeeds().isEmpty());
        var tillage = map.fieldDemand(farm, map.economy, Map.of());
        assertFalse(tillage.equipmentNeeds().isEmpty());
        assertTrue(tillage.equipmentNeeds().stream().noneMatch(tool -> tool.capacityConsumers().contains(FoodCatalog.BREAD)));
        var supported = map.fieldDemand(farm, map.economy, crops);
        assertTrue(supported.equipmentNeeds().stream().anyMatch(tool -> tool.capacityConsumers().contains(FoodCatalog.BREAD)));
        assertFalse(map.review().sourceRequests().isEmpty());
    }

    @Test void earlierNutritionAfterTheFirstMealInvalidatesTheOutstandingResidentTimer(
            @org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        var input = Files.writeString(root.resolve("colony.json"), """
                {"schema":2,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,
                 "startTick":0,"resident":0,"settlement":1}
                """);
        for (var clock : List.of("tick", "event")) {
            var folder = root.resolve(clock);
            assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", input.toString(), "--out", folder.toString(),
                    "--mode", clock, "--ticks", "68000"}, System.out, System.err));
            var events = Files.readAllLines(folder.resolve("events.jsonl")).stream()
                    .map(value -> com.google.gson.JsonParser.parseString(value).getAsJsonObject()).toList();
            long meal = events.stream().filter(row -> row.has("closed") && row.get("closed").getAsBoolean()
                    && row.get("resident").getAsString().equals("resident:2-5")).findFirst().orElseThrow().get("tick").getAsLong();
            // The meal moves with the work before it; the time until this resident's next hunger does not.
            var log = events.stream().filter(value -> value.has("nutrition") && value.get("tick").getAsLong() == meal + 11000).toList();
            assertTrue(log.stream().anyMatch(row -> row.get("resident").getAsString().equals("resident:2-5")));
            assertEquals(log.size(), log.stream().map(row -> row.get("resident").getAsString()).distinct().count());
        }
        assertEquals(0, SimulationMain.execute(new String[]{"compare", "--left", root.resolve("tick").toString(),
                "--right", root.resolve("event").toString(), "--policy", "exact"}, System.out, System.err));
    }

    private void assertRepeatedMeal(Path dir, String profile) throws Exception {
        var scenario = dir.resolve("cycle.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"%s","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """.formatted(profile));
        var output = dir.resolve("cycle");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", "144000", "--out", output.toString()}, System.out, System.err));
        var events = Files.readAllLines(output.resolve("events.jsonl")).stream()
                .map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject()).toList();
        var calendar = Files.readAllLines(output.resolve("daily.csv"));
        var heading = Arrays.asList(calendar.getFirst().split(","));
        long sampled = 0, hungry = 0, exhausted = 0, eaten = 0, start = 0;
        var unit = events.stream().filter(row -> row.has("nutrition")).mapToLong(row -> row.get("tick").getAsLong()).min().orElseThrow();
        for (var data : calendar.subList(1, calendar.size())) {
            var cells = data.split(",");
            assertEquals(start, Long.parseLong(cells[heading.indexOf("fromTick")]));
            long edge = Long.parseLong(cells[heading.indexOf("toExclusive")]);
            long count = Long.parseLong(cells[heading.indexOf("residentTicks")]);
            assertEquals((edge - start) * 6, count);
            long granted = Long.parseLong(cells[heading.indexOf("grantedTicks")]);
            long pending = Long.parseLong(cells[heading.indexOf("handoffTicks")]);
            long vacant = Long.parseLong(cells[heading.indexOf("unassignedTicks")]);
            assertEquals(count, granted + pending + vacant);
            assertTrue(granted >= 0 && pending >= 0 && vacant >= 0);
            long duration = Long.parseLong(cells[heading.indexOf("hungryTicks")]);
            long zero = Long.parseLong(cells[heading.indexOf("zeroSatietyTicks")]);
            assertTrue(duration <= count && zero <= duration && zero >= 0);
            assertEquals((double) duration / count, Double.parseDouble(cells[heading.indexOf("hungryShare")]));
            if (start == 0) {
                assertEquals(0, zero);
                assertEquals(events.stream().filter(row -> row.has("nutrition") && row.get("tick").getAsLong() < edge)
                        .mapToLong(row -> edge - row.get("tick").getAsLong()).sum(), duration);
            }
            sampled += count; hungry += duration; exhausted += zero;
            eaten += Long.parseLong(cells[heading.indexOf("meals")]);
            start = edge;
        }
        assertEquals(events.getLast().get("tick").getAsLong() + 1, start);
        assertEquals(6 * start, sampled);
        assertEquals(2, eaten);
        assertTrue(exhausted > 0 && hungry > exhausted);
        assertEquals(events.stream().filter(row -> row.has("nutrition") && row.getAsJsonObject("nutrition")
                .get("status").getAsString().equals("HUNGRY")).mapToLong(row -> row.get("tick").getAsLong())
                .min().orElseThrow(), unit);
        var picks = events.stream().filter(row -> row.has("action")
                && row.get("action").getAsString().equals("CELL_HARVESTED")).toList();
        var charges = events.stream().filter(row -> row.has("action") && row.has("stationId")
                && row.get("stationId").getAsString().equals("station:oven")
                && row.get("action").getAsString().equals("ATTENDED_START")).toList();
        var meals = events.stream().filter(row -> row.has("closed") && row.get("closed").getAsBoolean()).toList();
        assertEquals(6, picks.size());
        assertEquals(2, charges.size());
        var flows = new TreeMap<String, String[]>();
        for (var line : Files.readAllLines(output.resolve("flows.csv")).stream().skip(1).toList()) {
            var columns = line.split(",");
            assertEquals("0", columns[10]);
            flows.put(columns[1], columns);
        }
        var grain = flows.get("minecraft:wheat");
        assertEquals("6", grain[3], "three cumulative actor counts per crop must credit three, not six");
        assertEquals("6", grain[6]);
        assertEquals("18", grain[8], "field return and two internal bread legs per wheat");
        var bread = flows.get("minecraft:bread");
        assertEquals("2", bread[4]);
        assertEquals("2", bread[7]);
        assertEquals("0", bread[9]);
        var entries = Files.readAllLines(output.resolve("tools.csv"));
        String[] hoe = entries.stream().filter(line -> line.contains(",minecraft:stone_hoe,")).findFirst().orElseThrow().split(",");
        assertEquals("130", hoe[3]);
        assertEquals("65", hoe[5]);
        assertTrue(Integer.parseInt(hoe[4]) > 0);
        assertEquals(130 + Integer.parseInt(hoe[4]) - 65, Integer.parseInt(hoe[6]));
        assertTrue(Long.parseLong(hoe[11]) < Long.parseLong(hoe[10]), "wear before station payment");
        assertEquals("false", hoe[13]);
        assertEquals("false", hoe[14]);
        assertEquals(1, Integer.parseInt(hoe[15]));
        assertEquals(0, Integer.parseInt(hoe[16]));
        assertEquals(130 - Integer.parseInt(hoe[6]), Integer.parseInt(hoe[17]));
        assertEquals(Long.parseLong(hoe[11]), Long.parseLong(hoe[18]),
                "the worn tool retained its last physical point until repair");
        assertEquals(2, meals.size());
        assertNotEquals(meals.getFirst().get("resident"), meals.getLast().get("resident"));
        assertTrue(picks.get(3).get("tick").getAsLong() > meals.getFirst().get("tick").getAsLong());
        assertEquals(picks.getFirst().get("toolId"), picks.getLast().get("toolId"));
        assertTrue(picks.get(3).get("damage").getAsInt() > picks.get(2).get("damage").getAsInt());
        assertEquals(WorkshopGrove.HEIGHT, events.stream().filter(row -> row.has("action")
                && row.get("action").getAsString().equals("LOG_REMOVED")).count());
        assertEquals(3, charges.getFirst().get("readyFuel").getAsInt());
        boolean processing = profile.equals("workshop-carpentry");
        assertEquals(3, charges.getLast().get("readyFuel").getAsInt(), "the rest of the whole tree refills the oven");
        var inventory = events.stream().filter(row -> row.has("storedBoards")).toList();
        assertEquals(processing ? List.of(4, 1, 0) : List.of(0, 0),
                inventory.stream().map(row -> row.get("storedBoards").getAsInt()).toList());
        if (processing) {
            assertTrue(inventory.getFirst().get("tick").getAsLong() < charges.getFirst().get("tick").getAsLong());
            assertEquals(0, inventory.getFirst().get("storedBread").getAsInt());
        }
        for (var charge : charges) assertEquals(0, charge.get("burnRemaining").getAsLong());
        assertEquals(2, events.stream().filter(row -> row.has("command")
                && row.get("command").getAsString().equals("BAKERY_RECEIPT")).count());
        assertTrue(meals.getLast().get("tick").getAsLong() > charges.getLast().get("tick").getAsLong());
        assertTrue(meals.getLast().get("revision").getAsLong() > meals.getFirst().get("revision").getAsLong());
        assertTrue(events.stream().anyMatch(row -> row.has("nutrition")
                && row.get("tick").getAsLong() > meals.getFirst().get("tick").getAsLong()
                && row.get("tick").getAsLong() < meals.getLast().get("tick").getAsLong()));
    }

    @Test void oneSmallPlotCannotPromiseAnEntireBakingBatch(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("thin.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-thin","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var output = dir.resolve("control");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", "96000", "--out", output.toString()}, System.out, System.err));
        var observed = Files.readAllLines(output.resolve("events.jsonl")).stream()
                .map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject()).toList();
        var refusal = observed.getLast();
        assertFalse(refusal.get("harvestAdmitted").getAsBoolean());
        assertEquals(0, refusal.get("claimedSources").getAsInt());
        assertEquals(102, refusal.get("missingWheat").getAsInt());
        assertEquals(1, refusal.get("workSources").getAsInt());
        var gate = refusal.getAsJsonObject("fieldGate");
        assertEquals(1, gate.get("eligibleRipeCells").getAsLong());
        assertEquals("NO_ACCEPTED_SOURCE", gate.get("admission").getAsString());
        assertTrue(gate.get("quotedBatches").getAsInt() > 0);
        var close = com.google.gson.JsonParser.parseString(Files.readString(output.resolve("manifest.json"))).getAsJsonObject();
        assertEquals(refusal.get("fieldGate"), close.getAsJsonObject("blockedHarvest").get("fieldGate"));
        assertTrue(observed.stream().noneMatch(row -> row.has("warehouseGrain") && row.get("warehouseGrain").getAsLong() > 0));
    }

    @Test void standingGrainRequiresAPublishedProductionSource(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var scenario = dir.resolve("harvest.json");
        Files.writeString(scenario, """
                {"schema":1,"profile":"workshop-harvest","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var result = dir.resolve("probe");
        assertEquals(0, SimulationMain.execute(new String[]{"run", "--scenario", scenario.toString(),
                "--mode", "tick", "--ticks", "96000", "--out", result.toString()}, System.out, System.err));
        var observed = Files.readAllLines(result.resolve("events.jsonl")).stream()
                .map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject()).toList();
        var approval = observed.stream().filter(row -> row.has("harvestAdmitted")).findFirst().orElseThrow();
        assertTrue(approval.get("harvestAdmitted").getAsBoolean());
        assertEquals(1, approval.get("claimedSources").getAsInt());
        assertFalse(approval.getAsJsonArray("tasks").toString().contains("pale_mirror:bread"));
        assertTrue(approval.get("missingBread").getAsInt() > 0);
        var effects = observed.stream().filter(row -> row.has("action")
                && row.get("action").getAsString().equals("FIELD_OUTPUT")).toList();
        assertEquals(3, effects.size());
        for (int i = 0; i < effects.size(); i++) {
            var row = effects.get(i);
            assertTrue(row.get("tick").getAsLong() > approval.get("tick").getAsLong());
            assertEquals(i + 1, row.get("grainInHand").getAsLong());
            assertEquals(0, row.get("warehouseGrain").getAsLong());
        }
        var firstReceipt = observed.stream().filter(row -> row.has("warehouseGrain")
                && row.get("warehouseGrain").getAsLong() > 0).findFirst().orElseThrow();
        assertTrue(firstReceipt.get("tick").getAsLong() > effects.getLast().get("tick").getAsLong());
        assertEquals(3, firstReceipt.get("warehouseGrain").getAsLong());
        assertEquals(0, firstReceipt.get("grainInHand").getAsLong());
        assertEquals("FIELD_STOCK_RESOURCE_TRANSFER", firstReceipt.get("action").getAsString());
        var reevaluated = observed.stream().filter(row -> row.has("missingWheat")
                && row.get("tick").getAsLong() > firstReceipt.get("tick").getAsLong()).findFirst().orElseThrow();
        assertTrue(reevaluated.getAsJsonArray("tasks").toString().contains("pale_mirror:bread"));
        assertEquals(approval.get("missingWheat").getAsLong() - 3, reevaluated.get("missingWheat").getAsLong());
        assertFalse(reevaluated.get("harvestAdmitted").getAsBoolean());
        var stationOpen = observed.stream().filter(row -> row.has("command")
                && row.get("command").getAsString().equals("STATION_RELEASE")).findFirst().orElseThrow();
        var inputs = observed.stream().filter(row -> row.has("phase") && row.has("action")
                && row.get("action").getAsString().equals("RESOURCE_TRANSFER")
                && row.get("tick").getAsLong() > reevaluated.get("tick").getAsLong()
                && row.get("tick").getAsLong() < stationOpen.get("tick").getAsLong()).toList();
        assertEquals(2, inputs.stream().filter(row -> row.get("phase").getAsString().equals("PLACE"))
                .filter(row -> row.get("atPort").getAsInt() == 3 && row.get("carrying").getAsInt() == 0).count());
        var putAway = observed.stream().filter(row -> row.has("command")
                && row.get("command").getAsString().equals("BAKERY_RECEIPT")).findFirst().orElseThrow();
        assertEquals(1, stationOpen.get("bread").getAsInt());
        assertEquals(1, putAway.get("storedBread").getAsInt());
        var spending = observed.stream().filter(row -> row.has("command")
                && row.get("command").getAsString().equals("MEAL_AVAILABILITY")).findFirst().orElseThrow();
        assertEquals(0, spending.get("previous").getAsLong());
        assertEquals(1, spending.get("now").getAsLong());
        var meals = observed.stream().filter(row -> row.has("carriedBread")).toList();
        var taking = meals.stream().filter(row -> row.get("event").getAsString().equals("RESOURCE_TRANSFER")).findFirst().orElseThrow();
        var eating = meals.stream().filter(row -> row.get("event").getAsString().equals("EATING")).findFirst().orElseThrow();
        var debits = meals.stream().filter(row -> row.get("event").getAsString().equals("RESOURCE_CONSUME")).toList();
        assertEquals(1, debits.size());
        var debit = debits.getFirst();
        assertEquals(0, taking.get("breadInStore").getAsLong());
        assertEquals(1, taking.get("carriedBread").getAsLong());
        assertEquals(0, debit.get("carriedBread").getAsLong());
        assertEquals(0, debit.get("meals").getAsLong());
        assertTrue(eating.get("tick").getAsLong() < debit.get("tick").getAsLong());
        assertEquals(eating.get("wake"), debit.get("tick"));
        var settled = meals.getLast();
        assertTrue(settled.get("closed").getAsBoolean());
        assertEquals(taking.get("resident"), settled.get("resident"));
        assertEquals(1, settled.get("meals").getAsLong());
        assertTrue(settled.getAsJsonObject("reading").get("satietyUnits").getAsInt() >
                debit.getAsJsonObject("reading").get("satietyUnits").getAsInt());
        assertTrue(putAway.get("tick").getAsLong() > stationOpen.get("tick").getAsLong());
        assertEquals(3, observed.stream().filter(row -> row.has("applied") && row.get("applied").getAsBoolean()
                && row.get("action").getAsString().equals("CELL_PLANTED") && row.get("crop").getAsString().equals("GROWING")
                && row.get("tick").getAsLong() < approval.get("tick").getAsLong()).count());
    }
}
