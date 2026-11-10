package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierFileStore;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Existing declared-contract custody fixture, not an autonomous market match.
 * The shared production file store/replayer remains the only durable writer.
 * Adapters prepare ordinary proposals; this prototype does not shard persistence. */
final class ShipmentRecoveryExperiment {
    static void run(ExperimentDispatch.Mode mode, Path directory, List<String> checks) throws Exception {
        Files.createDirectories(directory);
        child(mode, directory, "load", 23);
        child(mode, directory, "resume", 0);
        checks.addAll(Files.readAllLines(directory.resolve("recovery-checks.txt")));
    }
    private static void child(ExperimentDispatch.Mode mode, Path directory, String phase, int expectedExit) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx1g", "-cp", System.getProperty("java.class.path"), ShipmentRecoveryExperiment.class.getName(),
                mode.name(), directory.toAbsolutePath().toString(), phase)
                .redirectErrorStream(true).redirectOutput(directory.resolve(phase + ".log").toFile()).start();
        if (!process.waitFor(45, TimeUnit.SECONDS)) {
            process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS);
            throw new IllegalStateException("bounded recovery child timed out: " + phase);
        }
        check(process.exitValue() == expectedExit, "recovery child exit " + process.exitValue() + ": " + directory.resolve(phase + ".log"));
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("usage: <mode> <private directory> <load|resume>");
        var mode = ExperimentDispatch.Mode.valueOf(args[0]); var directory = Path.of(args[1]);
        System.out.println("pid=" + ProcessHandle.current().pid() + " mode=" + mode + " phase=" + args[2]);
        if (args[2].equals("load")) load(mode, directory);
        else if (args[2].equals("resume")) {
            var checks = new ArrayList<String>(); resume(mode, directory, checks);
            Files.write(directory.resolve("recovery-checks.txt"), checks);
        } else throw new IllegalArgumentException("unknown recovery phase");
    }
    private static void load(ExperimentDispatch.Mode mode, Path directory) throws Exception {
        if (Files.exists(directory.resolve("frontier-v3")))
            throw new IllegalArgumentException("load requires a new private experiment store");
        var state = GoodsTradeTest.reserved();
        var shipment = GoodsTradeTest.shipment(state);
        var owners = List.of(shipment.sender().settlementId(), shipment.receiver().settlementId());
        // Explicit initial endpoint precondition, as in GoodsTradeTest. Later
        // travel must use the actual COLD movement process, not fixture relocation.
        state = state.withActorBody(shipment.execution().actorId(), shipment.sender().station().standingBody());
        var world = state.bootstrap().worldId();
        var codec = new FrontierWorldStateCodec();
        var config = FrontierWorldRuntimeDefinition.configuration(state.bootstrap());
        var initial = new CheckpointImage(world, Revision.ZERO, new SimInstant(0), codec.encode(state), config.initialSchedules(), List.of());
        try (var journal = new Journal(directory, initial); var host = new ExperimentDispatch(mode, owners)) {
            var basis = journal.state;
            journal.append(host.submit(owners.getFirst(), () -> ShipmentProcess.dispatch(basis, owners.getFirst(), shipment, 1))
                    .get(15, TimeUnit.SECONDS), 1);
            var loading = journal.state;
            journal.append(host.submit(owners.getFirst(), () -> ShipmentProcess.plan(loading,
                    ShipmentProcess.progress(shipment.id(), 2), 2)).get(15, TimeUnit.SECONDS), 2);
            var loaded = journal.state.shipments().shipments().get(shipment.id());
            check(loaded.status() == Shipment.Status.CARRYING, "real loading did not retain carrying state");
            check(journal.state.inventory().fungibleResources().accounts().get(loaded.carriedAccountId())
                    .lotQuantities().equals(shipment.lotQuantities()), "loaded lot quantity differs");
            Files.writeString(directory.resolve("loaded-state.sha256"), digest(codec.encode(journal.state)));
            System.out.println("HALT_AFTER_DURABLE_LOAD revision=" + journal.revision.value());
            System.out.flush();
            // Task-owned child only: bypass close/shutdown after the production
            // store has acknowledged DURABLE_BEFORE_EFFECT for the cargo.
            Runtime.getRuntime().halt(23);
        }
    }
    private static void resume(ExperimentDispatch.Mode mode, Path directory, List<String> checks) throws Exception {
        var codec = new FrontierWorldStateCodec();
        Shipment shipment;
        try (var journal = new Journal(directory, null)) {
            shipment = journal.state.shipments().shipments().get(new SubjectId("shipment:goods-first"));
            check(shipment != null && shipment.status() == Shipment.Status.CARRYING, "crash recovery lost loaded shipment");
        }
        var owners = List.of(shipment.sender().settlementId(), shipment.receiver().settlementId());
        // A separate JVM reconstructs from the unchanged initial snapshot and
        // forced WAL. No old actor memory or parent canonical state is supplied.
        try (var journal = new Journal(directory, null); var host = new ExperimentDispatch(mode, owners)) {
            check(digest(codec.encode(journal.state)).equals(Files.readString(directory.resolve("loaded-state.sha256"))),
                    "recovery differs from loaded predecessor");
            long buyerBalance = journal.state.inventory().economics().require(GoodsTradeTest.BUYER).balance().raw();
            for (int step = 0; step < 64; step++) {
                var basis = journal.state;
                var current = basis.shipments().shipments().get(shipment.id());
                if (current.status() == Shipment.Status.DELIVERED) break;
                var movement = basis.actorMovements().get(shipment.execution().actorId());
                long next = movement == null ? journal.tick + 1 : Math.max(journal.tick + 1,
                        movement.coldTravel().map(io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute::arrivalTick)
                                .orElse(journal.tick + 1));
                var events = host.submit(owners.getLast(), () -> movement == null
                        ? ShipmentProcess.plan(basis, ShipmentProcess.progress(shipment.id(), next), next)
                        : ActorMovementProcess.plan(basis, ActorMovementProcess.progress(movement, next), next))
                        .get(15, TimeUnit.SECONDS);
                journal.append(events, next);
            }
            var delivered = journal.state.shipments().shipments().get(shipment.id());
            check(delivered.status() == Shipment.Status.DELIVERED, "bounded actual COLD journey did not deliver");
            check(journal.state.inventory().economics().require(GoodsTradeTest.BUYER).balance().raw() == buyerBalance,
                    "transport prematurely paid seller");
            check(!journal.state.inventory().fungibleResources().accounts().containsKey(shipment.carriedAccountId()),
                    "delivered cargo still has a second carried account");
            var reception = delivered.reception().orElseThrow();
            var contract = journal.state.companies().goodsTrade().contracts().get(GoodsTradeTest.CONTRACT);
            var acceptance = new GoodsTradeAccepted(new GoodsTradeAcceptance(reception.id(), contract.id(), 0,
                    GoodsShipmentTitle.received(journal.state, delivered, contract, reception.id(), reception.claimId(), reception.lotQuantities(), false)));
            journal.append(List.of(new ProposedEvent(GoodsTradeTest.BUYER, acceptance)), journal.tick + 1);
            long afterAcceptance = journal.state.inventory().economics().require(GoodsTradeTest.BUYER).balance().raw();
            check(afterAcceptance == buyerBalance - contract.outstandingPrice().raw(), "payment differs from actual contract");
            var beforeDuplicate = journal.state; long beforeRevision = journal.revision.value();
            try {
                journal.append(List.of(new ProposedEvent(GoodsTradeTest.BUYER, acceptance)), journal.tick + 1);
                throw new AssertionError("duplicate acceptance was accepted");
            } catch (IllegalArgumentException expected) {
                check(journal.state == beforeDuplicate && journal.revision.value() == beforeRevision, "rejected duplicate changed state");
            }
            journal.append(List.of(new ProposedEvent(shipment.id(), new ShipmentReceiptAcknowledged(
                    shipment.id(), delivered.revision(), reception.id()))), journal.tick + 1);
            Files.writeString(directory.resolve("accepted-state.sha256"), digest(codec.encode(journal.state)));
            check(journal.types.getOrDefault("frontier.actor_movement_cold_advanced", 0) > 0,
                    "fixture did not exercise actual COLD travel");
            Files.writeString(directory.resolve("journey-events.txt"), journal.types.toString());
        }
        try (var journal = new Journal(directory, null)) {
            check(digest(codec.encode(journal.state)).equals(Files.readString(directory.resolve("accepted-state.sha256"))),
                    "second recovery changed accepted inventory/payment");
            checks.add(mode + ": actual shipment load -> abrupt JVM halt -> fresh JVM recovery -> COLD travel -> unload -> pay once -> second recovery PASS");
        }
    }

    private static final class Journal implements AutoCloseable {
        private final FrontierFileStore store;
        private final PayloadCodecs codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        private final FrontierWorldStateCodec codec = new FrontierWorldStateCodec();
        private FrontierWorldState state;
        private Revision revision;
        private long tick;
        private List<ScheduledAction> schedules;
        private final Map<String, Integer> types = new TreeMap<>();
        Journal(Path directory, CheckpointImage initial) {
            store = new FrontierFileStore(directory, codecs);
            if (initial != null) store.installSnapshot(new SnapshotRecord(initial, 0));
            var recovery = store.recover(initial == null ? new WorldId("frontier:goods-trade-core") : initial.worldId());
            var cp = recovery.checkpoint().orElseThrow().checkpoint();
            var basis = codec.decode(cp.canonicalState());
            var engine = FrontierEngines.recoverCanonicalStateAccess(FrontierWorldRuntimeDefinition.configuration(basis.bootstrap()), recovery);
            var restored = engine.checkpoint();
            state = engine.canonicalState().state(); revision = restored.revision(); tick = restored.instant().ticks(); schedules = restored.schedules();
        }
        void append(List<ProposedEvent> proposals, long at) {
            var transaction = new TransactionId("transaction:pekko-experiment-" + revision.next().value());
            var instant = new SimInstant(at); var events = new ArrayList<FrontierEvent>();
            for (int index = 0; index < proposals.size(); index++) {
                var proposal = proposals.get(index);
                events.add(new FrontierEvent(FrontierEvent.SCHEMA_VERSION, new EventId("event:pekko-experiment-"
                        + revision.next().value() + "-" + index), transaction, state.bootstrap().worldId(), revision.next(), instant,
                        proposal.subject(), CauseChain.root(new CommandId("command:pekko-experiment-" + revision.next().value())), proposal.payload()));
            }
            var record = new TransactionRecord(transaction, state.bootstrap().worldId(), revision.next(), instant, events);
            var next = TransactionReplayer.replayFrom(state.bootstrap().worldId(), state, revision, new SimInstant(tick),
                    schedules, List.of(record), FrontierWorldRuntimeDefinition::reduce, codec, FrontierWorldStateTransitionValidator.INSTANCE);
            store.append(record, Durability.DURABLE_BEFORE_EFFECT);
            proposals.forEach(event -> types.merge(event.payload().type(), 1, Integer::sum));
            state = next.state(); revision = next.revision(); tick = next.instant().ticks(); schedules = next.schedules();
        }
        public void close() throws Exception { store.close(); }
    }
    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static void check(boolean condition, String detail) { PekkoIsolationExperiment.check(condition, detail); }
}
