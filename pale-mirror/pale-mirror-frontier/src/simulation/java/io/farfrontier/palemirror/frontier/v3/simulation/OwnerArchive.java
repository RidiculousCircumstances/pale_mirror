package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.land.InitialSiteUsePlan;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.*;

/** Read-only inspection of the pinned R2DBC COPY payloads. SQL statements
 * are never executed. Recovered projections alone cannot start a simulation. */
final class OwnerArchive {
    private static final String EVENTS = "COPY public.event_journal (slice, entity_type, persistence_id, seq_nr, db_timestamp, event_ser_id, event_ser_manifest, event_payload, deleted, writer, adapter_manifest, tags, meta_ser_id, meta_ser_manifest, meta_payload) FROM stdin;";
    private static final String SNAPSHOTS = "COPY public.snapshot (slice, entity_type, persistence_id, seq_nr, write_timestamp, ser_id, ser_manifest, snapshot, meta_ser_id, meta_ser_manifest, meta_payload) FROM stdin;";
    private static final int MAX_BYTES = 268435456;

    private OwnerArchive() { }

    private static Map<String, Object> actorSeeds(FrontierBootstrap world) {
        if (world == null) return Map.of();
        var result = new TreeMap<String, Object>();
        for (var actor : OwnedActorDeclaration.of(world).values()) {
            var pair = InitialActorOwners.of(world, actor);
            String digest = keyHash(pair.authority().owner());
            result.put("resident-authority|" + digest, pair.authority());
            result.put("resident-body|" + digest, pair.body());
        }
        for (var home : world.settlements()) {
            var id = new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id());
            var roster = home.residents().stream().map(person -> person.id()).toList();
            result.put("settlement-household|" + keyHash(id),
                    SettlementActivityState.fresh(id, roster, world.ruleset().residentLife()));
        }
        return result;
    }

    private static String keyHash(CanonicalOwnerId owner) {
        return ScenarioRun.sha((owner.world().value() + (char) 0 + owner.subject().value())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static final class History {
        final String type;
        final TreeMap<Long, byte[]> events = new TreeMap<>();
        long boundary;
        byte[] snapshot;

        History(String type) { this.type = type; }

        void accept(boolean image, long sequence, byte[] bytes) {
            if (sequence < 1) throw new IllegalArgumentException("invalid journal sequence");
            if (image) {
                if (snapshot != null) throw new IllegalArgumentException("ambiguous latest snapshot");
                snapshot = bytes;
                boundary = sequence;
            } else if (events.putIfAbsent(sequence, bytes) != null)
                throw new IllegalArgumentException("duplicate owner event");
        }

        <S> S replay(Function<byte[], S> decode, BiFunction<S, byte[], S> apply) {
            var value = decode.apply(snapshot);
            for (var event : events.tailMap(boundary, false).values()) value = apply.apply(value, event);
            return value;
        }

        long last() {
            return events.isEmpty() ? boundary : Math.max(boundary, events.lastKey());
        }

        private void verifyLand(LandUseOwnerState land) {
            try {
                var directory = Files.createTempDirectory("owner-land-cells-");
                try {
                    var encoded = LandUseOwnerCodec.snapshot(land, new LandSurveyArchive(directory));
                    if (!MessageDigest.isEqual(encoded, snapshot)) throw new IllegalArgumentException("land digest mismatch");
                } finally {
                    try (var parts = Files.list(directory)) {
                        for (var file : parts.toList()) Files.delete(file);
                    }
                    Files.delete(directory);
                }
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        Object recover(FrontierBootstrap initial, DecisionBarrier barrier, Object base) {
            if (last() - boundary != events.tailMap(boundary, false).size())
                throw new IllegalArgumentException("owner suffix gap for " + type);
            if (snapshot == null && type.equals("exact-equipment")) {
                var tool = ExactEquipmentOwnerRecord.State.empty();
                for (var bytes : events.values()) tool = tool.apply(ExactEquipmentOwnerCodec.event(bytes));
                if (tool.journalSequence() != last() || last() == 0)
                    throw new IllegalArgumentException("missing equipment creation");
                return tool;
            }
            if (initial != null && type.equals("land-use") && (snapshot == null || events.headMap(boundary, true).size() == boundary)) {
                var owner = new CanonicalOwnerId(initial.worldId(), CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land"));
                var rights = InitialSiteUsePlan.initial(initial, new ResourceSiteState(Map.of(), Map.of(), Map.of()), ExtractionSiteState.empty());
                var land = new LandUseOwnerState(owner, rights);
                for (var entry : events.entrySet()) {
                    land = LandUseOwnerCodec.change(entry.getValue()).apply(land);
                    if (entry.getKey() == boundary) verifyLand(land);
                }
                return land;
            }
            if (snapshot == null && base instanceof SettlementActivityState activity) {
                // The natural host supplies its default opening diet here.
                // An unpublished owner with no stream has no proof of this boundary.
                var dining = Set.copyOf(SeatPlace.authored(
                        initial, activity.owner().subject(),
                        BuildingDefinition.ZoneUse.DINING));
                for (var bytes : events.values())
                    activity = SettlementActivityCodec.event(bytes).apply(activity).requireDiningSeats(dining);
                return activity;
            }
            if (snapshot == null && base instanceof ResidentAuthorityState authority) {
                for (var bytes : events.values()) authority = ResidentAuthorityCodec.event(bytes).apply(authority);
                return authority;
            }
            if (snapshot == null && base instanceof ActorBodyOwnerState physical) {
                for (var bytes : events.values()) physical = physical.apply(ActorBodyOwnerCodec.event(bytes), initial.bounds());
                return physical;
            }
            if (snapshot == null) return "genesis-required";
            if (type.equals("land-use"))
                return replay(LandUseOwnerCodec::snapshot, (s, data) -> LandUseOwnerCodec.change(data).apply(s));
            return switch (type) {
                case "fungible-stock" -> {
                    var state = replay(ResourceStockCodec::snapshot, barrier::stock);
                    yield state;
                }
                case "settlement-household" -> {
                    var state = replay(SettlementActivityCodec::snapshot, (s, data) -> SettlementActivityCodec.event(data).apply(s));
                    yield state;
                }
                case "exact-equipment" -> {
                    var state = replay(ExactEquipmentOwnerCodec::snapshot, (s, data) -> s.apply(ExactEquipmentOwnerCodec.event(data)));
                    if (state.journalSequence() != last()) throw new IllegalArgumentException("equipment sequence mismatch");
                    yield state;
                }
                case "settlement-economy" -> replay(data -> barrier.observe(SettlementEconomyCodec.snapshot(data)),
                        (s, data) -> barrier.observe(SettlementEconomyCodec.event(data).apply(s)));
                case "extraction" -> replay(ExtractionOwnerCodec::snapshot,
                        (s, data) -> ExtractionOwnerCodec.event(data).apply(s));
                case "cultivation" -> replay(CultivationOwnerCodec::snapshot,
                        (s, data) -> CultivationOwnerCodec.event(data).apply(s));
                case "forestry" -> replay(ForestryOwnerCodec::snapshot,
                        (s, data) -> ForestryOwnerCodec.event(data).apply(s));
                case "production-station" -> replay(ProductionStationOwnerCodec::snapshot,
                        (s, data) -> ProductionStationOwnerCodec.event(data).apply(s));
                case "resident-authority" -> replay(ResidentAuthorityCodec::snapshot,
                        (s, data) -> ResidentAuthorityCodec.event(data).apply(s));
                case "resident-body" -> {
                    if (initial != null)
                        yield replay(ActorBodyOwnerCodec::snapshot,
                                (s, data) -> s.apply(ActorBodyOwnerCodec.event(data), initial.bounds()));
                    ActorBodyOwnerCodec.snapshot(snapshot);
                    for (var bytes : events.tailMap(boundary, false).values()) ActorBodyOwnerCodec.event(bytes);
                    yield "bounds-required";
                }
                case "logistics" -> replay(LogisticsOwnerCodec::snapshot,
                        (s, data) -> LogisticsOwnerCodec.event(data).apply(s));
                case "resident-behaviour" -> replay(ResidentBehaviourCodec::snapshot,
                        (s, data) -> ResidentBehaviourCodec.event(data).apply(s));
                case "trade" -> replay(TradeOwnerCodec::snapshot,
                        (s, data) -> TradeOwnerCodec.event(data).apply(s));
                default -> throw new IllegalArgumentException("unsupported archive owner " + type);
            };
        }
    }

    private static String describe(String key, Object projection) {
        if (projection instanceof String reason) return reason;
        CanonicalOwnerId owner = switch (projection) {
            case WorldRegistration state -> state.owner();
            case ExactEquipmentOwnerRecord.State state -> state.equipment().orElseThrow().owner();
            case ActorBodyOwnerState state -> state.body().owner();
            case LandUseOwnerState state -> state.owner();
            case SettlementEconomyState state -> state.owner();
            case SettlementActivityState state -> state.owner();
            case ResourceStockState state -> state.owner();
            case ForestryOwnerState state -> state.owner();
            case ExtractionOwnerState state -> state.owner();
            case CultivationOwnerState state -> state.owner();
            case ResidentAuthorityState state -> state.owner();
            case ResidentBehaviourState state -> state.owner();
            case TradeOwnerState state -> state.owner();
            case LogisticsOwnerState state -> state.owner();
            case ProductionStationOwnerState state -> state.owner();
            default -> throw new IllegalArgumentException("unrecognised projection");
        };
        var digest = keyHash(owner);
        if (!key.endsWith("|" + digest)) throw new IllegalArgumentException("projection assigned to another owner");
        return owner.subject().value();
    }

    private static Map<String, History> read(Path file, String expected) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES)
            throw new IOException("missing or oversized owner archive");
        var result = new TreeMap<String, History>();
        var tables = new HashSet<String>();
        boolean inside = false, image = false;
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unreachable) { throw new AssertionError(unreachable); }
        try (var input = new DigestInputStream(Files.newInputStream(file), digest);
             var source = new BufferedReader(new InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = source.readLine()) != null) {
                if (!inside) {
                    if (!line.startsWith("COPY ")) continue;
                    if (!Set.of(EVENTS, SNAPSHOTS).contains(line) || !tables.add(line))
                        throw new IllegalArgumentException("unsupported or duplicate COPY header");
                    image = line.equals(SNAPSHOTS);
                    inside = true;
                    continue;
                }
                if (line.equals("\\.")) {
                    inside = false;
                    continue;
                }
                var row = line.split("\\t", -1);
                if (row.length != (image ? 11 : 15) || !row[2].startsWith(row[1] + "|") || row[1].length() <= 37)
                    throw new IllegalArgumentException("invalid owner archive row");
                var type = row[1].substring(0, row[1].length() - 37);
                var history = result.computeIfAbsent(row[2], key -> new History(type));
                long sequence = Long.parseLong(row[3]);
                if (!image && row[8].equals("t")) {
                    if (!row[5].equals("0")) throw new IllegalArgumentException("unknown deletion format");
                    continue;
                }
                if (!row[5].equals("4") || !row[6].isEmpty() || !row[7].startsWith("\\\\x")
                        || !image && (!row[8].equals("f") || !row[10].isEmpty()))
                    throw new IllegalArgumentException("unsupported serializer or visibility");
                history.accept(image, sequence, HexFormat.of().parseHex(row[7], 3, row[7].length()));
            }
        }
        if (inside || tables.size() != 2 || !HexFormat.of().formatHex(digest.digest()).equals(expected))
            throw new IllegalArgumentException("incomplete or altered journal export");
        return result;
    }

    private static Map<String, Object> census(Collection<Object> recovered, FrontierBootstrap initial, OptionalLong barrier) {
        var authority = new TreeMap<SubjectId, ResidentAuthorityState>();
        var observations = new TreeMap<SubjectId, ActorBodyOwnerState>();
        for (var state : recovered) {
            if (state instanceof ResidentAuthorityState person) authority.put(person.owner().subject(), person);
            if (state instanceof ActorBodyOwnerState body) observations.put(body.body().owner().subject(), body);
        }
        var residents = new TreeMap<String, Object>();
        var samples = new TreeMap<String, Object>();
        var bodies = new TreeSet<String>();
        var homes = new TreeSet<String>();
        var grants = new TreeMap<String, Object>();
        var stores = new TreeMap<String, Object>();
        var decisions = new TreeMap<String, Object>();
        for (var state : recovered) {
            if (state instanceof ActorBodyOwnerState physical) {
                bodies.add(physical.body().owner().subject().value());
            } else if (state instanceof SettlementActivityState home) {
                homes.add(home.owner().subject().value());
                for (var person : home.people().entrySet()) {
                    var reading = person.getValue();
                    var worker = authority.get(person.getKey());
                    var body = observations.get(person.getKey());
                    if (barrier.isPresent() && worker != null && worker.profile().isPresent() && body != null) {
                        var life = initial.ruleset().residentLife();
                        var tick = barrier.getAsLong();
                        int rate = worker.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
                        var intake = reading.nutrition().accrueThrough(tick, life, rate);
                        boolean living = worker.alive() && body.body().location().condition().status() == ActorLifeStatus.ALIVE;
                        var deprivation = living ? reading.starvation().integrateThrough(reading.nutrition(), tick, life, rate) : reading.starvation();
                        samples.put(person.getKey().value(), Map.of("date", tick, "alive", living,
                                "satiety", intake.satietyUnits(), "hungry", intake.wantsFood(life),
                                "empty", intake.satietyUnits() == 0, "severity", deprivation.severityUnits(),
                                "age", tick - reading.nutrition().lastEvaluatedTick()));
                    }
                    if (residents.containsKey(person.getKey().value())) throw new IllegalArgumentException("resident belongs to two homes");
                    residents.put(person.getKey().value(), Map.of("home", home.owner().subject().value(), "satiety", reading.nutrition().satietyUnits(),
                            "evaluated", reading.nutrition().lastEvaluatedTick(), "meals", reading.mealsConsumed(),
                            "severity", reading.starvation().severityUnits(), "mealOpen", reading.meal().isPresent(),
                            "productionOpen", reading.production().isPresent()));
                }
            } else if (state instanceof ResidentAuthorityState worker) {
                grants.put(worker.owner().subject().value(), Map.of("granted", worker.current().isPresent(),
                        "pending", worker.pending().isPresent(), "continuations", worker.continuations().size()));
            } else if (state instanceof ResourceStockState home) {
                var quantities = new TreeMap<String, Long>();
                for (var lot : home.resources().lots().values()) quantities.merge(lot.itemKind(), (long) lot.quantity(), Math::addExact);
                stores.put(home.owner().subject().value(), Map.of("allCustodies", quantities,
                        "sha256", ScenarioRun.sha(ResourceStockCodec.snapshot(home))));
            } else if (state instanceof SettlementEconomyState home) {
                decisions.put(home.owner().subject().value(), Map.of("revision", home.revision(), "admitted", home.productionAdmitted(),
                        "selected", home.production().map(plan -> plan.sequence()).orElse(0L)));
            }
        }
        if (homes.isEmpty() || !homes.equals(stores.keySet()) || !homes.equals(decisions.keySet())
                || !residents.keySet().equals(grants.keySet()) || !residents.keySet().equals(bodies))
            throw new IllegalArgumentException("incomplete owner census: households=" + homes.size()
                    + ", stocks=" + stores.size() + ", economies=" + decisions.size()
                    + ", person accounts=" + residents.size() + ", authorities=" + grants.size()
                    + ", bodies=" + bodies.size());
        return Map.of("people", residents, "atBoundary", samples, "authorities", grants, "stock", stores, "production", decisions);
    }

    static int inspect(Map<String, String> options, PrintStream output) throws IOException {
        if (!options.keySet().equals(Set.of("journal", "sha256"))
                && !options.keySet().equals(Set.of("journal", "sha256", "genesis"))
                && !options.keySet().equals(Set.of("journal", "sha256", "genesis", "navigation", "tick"))
                && !options.keySet().equals(Set.of("journal", "sha256", "genesis", "navigation", "tick", "households"))
                && !options.keySet().equals(Set.of("journal", "sha256", "genesis", "navigation", "tick", "observations"))
                && !options.keySet().equals(Set.of("journal", "sha256", "genesis", "navigation", "tick", "observations", "receipts")))
            throw new IllegalArgumentException("inspect requires --journal FILE --sha256 HASH [--genesis FILE [--navigation FILE --tick T [--observations LOG [--receipts LOG]]]]");
        var barrier = new DecisionBarrier(options.containsKey("observations"), options.containsKey("receipts"));
        var histories = read(Path.of(options.get("journal")), options.get("sha256"));
        var world = histories.values().stream().filter(row -> row.type.equals("world-registration")).toList();
        if (world.size() != 1 || world.getFirst().events.size() != 1 || world.getFirst().last() != 1)
            throw new IllegalArgumentException("one world registration is required");
        var registration = WorldRegistrationCodec.decode(world.getFirst().events.get(1L));
        var image = options.containsKey("genesis") ? StoppedGenesis.read(Path.of(options.get("genesis"))) : null;
        var initial = image == null ? null : image.bootstrap();
        var layer = initial == null ? null : FrontierWorldState.initial(initial, image.forest());
        if (initial != null && (initial.seed() != registration.seed() || !initial.worldId().equals(registration.owner().world())
                || !InitialResourceDeclarations.from(initial, layer.inventory())
                    .registrationDigest(initial).equals(registration.bootstrapSha256())))
            throw new IllegalArgumentException("registration does not match the supplied genesis");
        var observation = new TreeMap<String, Long>();
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState geometry;
        if (options.containsKey("navigation")) {
            long tick = Long.parseLong(options.get("tick"));
            if (tick < 0) throw new IllegalArgumentException("invalid navigation date");
            geometry = NavigationCheckpointImage.readImage(Path.of(options.get("navigation")),
                    registration, tick, initial.bounds());
            if (geometry.revision() < 1) throw new IllegalArgumentException("missing or mismatched navigation barrier");
            observation.put("tick", tick);
            observation.put("revision", geometry.revision());
            observation.put("surveys", (long) geometry.surveys().size());
            observation.put("overlays", (long) geometry.cells().size());
        } else geometry = null;
        var owners = new TreeMap<String, Object>();
        var recovered = new TreeMap<String, Object>();
        var population = actorSeeds(initial);
        for (var entry : histories.entrySet()) {
            var history = entry.getValue();
            if (!entry.getKey().startsWith(history.type + "-" + registration.incarnation() + "|"))
                throw new IllegalArgumentException("owner from another incarnation");
            try {
                Object state = history.type.equals("world-registration") ? registration : history.recover(initial, barrier, population.get(history.type + entry.getKey().substring(entry.getKey().lastIndexOf('|'))));
                var reading = describe(entry.getKey(), state);
                recovered.put(entry.getKey(), state);
                owners.put(entry.getKey(), Map.of("snapshot", history.boundary, "end", history.last(), "reading", reading));
            } catch (RuntimeException rejected) {
                throw new IllegalArgumentException("invalid " + history.type + " recovery at " + history.boundary
                        + ".." + history.last() + ": " + rejected.getMessage(), rejected);
            }
        }
        var homes = options.containsKey("households") ? HouseholdReading.compare(recovered.values(), initial,
                registration.incarnation(), Long.parseLong(options.get("tick")), Path.of(options.get("households"))) : Map.of();
        var paired = options.containsKey("observations") ? barrier.compare(Path.of(options.get("observations")), registration.incarnation()) : Map.of();
        var receipts = options.containsKey("receipts") ? barrier.verifyReceipts(Path.of(options.get("receipts")),
                registration.incarnation()) : Map.of();
        long barrierTick = geometry == null ? -1 : Long.parseLong(options.get("tick"));
        var turn = geometry == null ? Map.of() : ArchiveFrontier.inspect(recovered.values(), barrierTick, initial.bounds(),
                layer.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(geometry)),
                (body, route) -> ArchiveRouteCoverage.read(initial, geometry, body.body().location().navigationProfile(), route, barrierTick));
        output.println(ScenarioRun.JSON.toJson(Map.of("requestedBoundary", turn, "evidence", Map.of("households", homes, "receipts", receipts, "comparison", paired), "incarnation", registration.incarnation(), "seed", registration.seed(),
                "genesis", registration.bootstrapSha256(), "owners", owners, "census", census(recovered.values(), initial, options.containsKey("tick") ? OptionalLong.of(Long.parseLong(options.get("tick"))) : OptionalLong.empty()), "navigation", observation, "executable", false,
                "required", List.of("verified package barrier", "live route coverage", "execution queues"))));
        return homes.containsKey("firstDifference") || paired.containsKey("firstDifference") || receipts.containsKey("firstDifference") ? 6 : 3;
    }
}
