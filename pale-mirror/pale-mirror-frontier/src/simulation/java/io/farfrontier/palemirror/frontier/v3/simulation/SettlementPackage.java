package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import com.google.gson.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec;
import java.util.*;
import java.nio.file.*;
import java.io.*;

/** Reusable natural-world genesis. The only binary input is the sealed
 * pre-application image, never a tick from a running or recovered economy. */
final class SettlementPackage {
    private SettlementPackage() { }

    static final String BINARY = "genesis.bin";
    private static final long LIMIT = 192L * 1024 * 1024;

    private static Map<String, Object> header(SettlementFoundation state, String producer, String terrain, byte[] bytes, byte[] inventory) {
        if (!producer.matches("[a-f0-9]{40}") || !terrain.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("unidentified generator revision or physical receipt");
        var result = new TreeMap<String, Object>();
        result.put("schema", 1);
        result.put("producer", producer);
        result.put("boundary", "DECLARATIONS_BEFORE_OWNER_START");
        result.put("simulationTick", 0);
        result.put("calendarOrigin", "PRE_ACTIVATION");
        result.put("dayTicks", state.world.ruleset().residentLife().dayTicks());
        result.put("seed", state.world.seed());
        result.put("profile", "settlement");
        result.put("settlement", state.home.value());
        result.put("world", state.world.worldId().value());
        result.put("residents", state.people.size());
        result.put("rules", state.world.ruleset().id());
        result.put("rulesSha256", state.world.ruleset().contentSha256());
        result.put("receiptSha256", terrain);
        result.put("geometrySha256", state.world.canonicalSha256());
        result.put("files", Map.of(BINARY, ScenarioRun.sha(bytes), "opening.json", ScenarioRun.sha(inventory)));
        return result;
    }

    private static JsonElement ordered(JsonElement value) {
        if (value.isJsonArray()) {
            var rows = new JsonArray();
            value.getAsJsonArray().forEach(item -> rows.add(ordered(item)));
            return rows;
        }
        if (!value.isJsonObject()) return value;
        var result = new JsonObject();
        new TreeMap<>(value.getAsJsonObject().asMap()).forEach((key, item) -> result.add(key, ordered(item)));
        return result;
    }

    static byte[] encode(Object record) {
        return ScenarioRun.JSON.toJson(ordered(ScenarioRun.JSON.toJsonTree(record))).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    static int create(Map<String, String> options, PrintStream out) throws IOException {
        if (!options.keySet().equals(Set.of("origin", "producer", "out")))
            throw new IllegalArgumentException("foundation requires --origin TERRAIN_RECEIPT_DIR --producer REVISION --out DIR");
        var input = Path.of(options.get("origin")).resolve("manifest.bin");
        var before = ScenarioRun.sha(contents(input, LIMIT));
        var state = new SettlementFoundation(StoppedGenesis.read(input));
        if (!before.equals(ScenarioRun.sha(contents(input, LIMIT))))
            throw new IllegalArgumentException("changed terrain proof");
        return seal(state, options.get("producer"), before, options.get("out"), out);
    }

    /** Found the same place anew under rules that lay the town out differently. The survey is the sealed one, so no
     * world is generated; trees under the new buildings are gone, those once cut for the old ones stay gone. */
    static int refound(Map<String, String> options, PrintStream out) throws IOException {
        if (!options.keySet().equals(Set.of("from", "rules", "producer", "out")))
            throw new IllegalArgumentException("refound requires --from FOUNDATION --rules PROFILE --producer REVISION --out DIR");
        var root = Path.of(options.get("from")); var sealed = open(root); var world = sealed.world;
        var receipt = JsonParser.parseString(Files.readString(root.resolve("manifest.json"))).getAsJsonObject().get("receiptSha256").getAsString();
        var founded = FrontierBootstrapper.create(world.worldId(), world.seed(), FrontierRulesets.installed(options.get("rules")), world.terrain());
        var built = FrontierGrayboxPlan.compileInitialSettlementFabric(founded).cells().keySet();
        var regions = new HashMap<io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion,
                Map<io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId, io.farfrontier.palemirror.frontier.v3.model.forestry.ForestTree>>();
        sealed.image.forest().regions().forEach((region, trees) -> {
            var standing = new HashMap<>(trees);
            standing.values().removeIf(tree -> java.util.stream.IntStream.range(0, tree.declaration().logs().size())
                    .anyMatch(log -> {
                        var at = tree.declaration().logs().position(tree.declaration().origin(), log);
                        // A tree also falls where the new town moved the ground under it.
                        return built.contains(at) || founded.terrain().surveyedTerrain().orElseThrow().cellAt(at).flatMap(cell -> cell.observedState())
                                .filter(state -> state.kind().equals(tree.declaration().logs().block(log).kind())).isEmpty();
                    }));
            if (!standing.isEmpty()) regions.put(region, standing);
        });
        var state = new SettlementFoundation(new FrontierGenesisCodec.Image(founded, new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState(regions)));
        return seal(state, options.get("producer"), receipt, options.get("out"), out);
    }

    private static int seal(SettlementFoundation state, String source, String before, String destination, PrintStream out) throws IOException {
        var binary = FrontierGenesisCodec.encode(state.image);
        var opening = encode(state.declaration());
        var descriptor = header(state, source, before, binary, opening);
        var target = Path.of(destination).toAbsolutePath().normalize();
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new IllegalArgumentException("foundation already exists");
        ScenarioRun.checkTarget(target);
        var temporary = Files.createTempDirectory(target.getParent(), ".settlement-");
        try {
            Files.write(temporary.resolve(BINARY), binary, StandardOpenOption.CREATE_NEW);
            Files.write(temporary.resolve("opening.json"), opening, StandardOpenOption.CREATE_NEW);
            Files.write(temporary.resolve("manifest.json"), encode(descriptor), StandardOpenOption.CREATE_NEW);
            open(temporary);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            if (Files.exists(temporary)) {
                for (String file : List.of(BINARY, "opening.json", "manifest.json"))
                    Files.deleteIfExists(temporary.resolve(file));
                Files.deleteIfExists(temporary);
            }
        }
        out.println(ScenarioRun.JSON.toJson(descriptor));
        return 0;
    }

    private static byte[] contents(Path file, long bound) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > bound)
            throw new IOException("missing or oversized " + file.getFileName());
        return Files.readAllBytes(file);
    }

    /** Open one sealed place under later rules that provably change only the
     * tool catalogue, the founders' supplies, the fuels they can make, the lots they carry, the leaves they may cut, how crews are sized or how residents choose work, so land, buildings and people stay identical. */
    static SettlementFoundation open(Path root, String profile) throws IOException {
        var sealed = open(root); var prior = sealed.world.ruleset();
        if (prior.id().equals(profile)) return sealed;
        var rules = FrontierRulesets.installed(profile);
        // A place prepared under the previous rules differs from the next ones only by its people's rest.
        var rested = FrontierRulesets.withRest(prior, profile);
        if (!Set.of(rested.contentSha256(), FrontierRulesets.withNightPeople(rested, profile).contentSha256(),
                FrontierRulesets.withSownFields(FrontierRulesets.withNightPeople(rested, profile), profile).contentSha256()).contains(rules.contentSha256())) requireDerived(sealed, prior, rules, profile);
        var world = sealed.world;
        return new SettlementFoundation(new FrontierGenesisCodec.Image(new FrontierBootstrap(world.worldId(), world.seed(), world.bounds(),
                world.settlements(), world.hive(), rules, world.terrain(), world.initialFieldLayouts()), sealed.image.forest()));
    }

    private static void requireDerived(SettlementFoundation sealed, FrontierRuleset prior, FrontierRuleset rules, String profile) {
        var tools = GrayboxToolProduction.pickaxeDigging(prior, profile);
        var supplied = FoundingSupplies.forParty(tools, profile, sealed.home, sealed.people.size());
        var charred = FrontierRulesets.withCharcoal(supplied, profile);
        var lots = FrontierRulesets.withBreadLots(supplied, profile);
        var charredLots = FrontierRulesets.withBreadLots(charred, profile);
        var reserving = FrontierRulesets.withFuelReserve(charredLots, profile);
        var renewing = FrontierRulesets.withRenewedTools(FrontierRulesets.withHarvestLots(FrontierRulesets.withStagedReserves(reserving, profile), profile), profile);
        var clearing = FrontierRulesets.withFoliageClearing(renewing, profile);
        var worked = FrontierRulesets.withWorkedThroughShifts(clearing, profile);
        if (!Set.of(tools.contentSha256(), supplied.contentSha256(), charred.contentSha256(), lots.contentSha256(), charredLots.contentSha256(),
                reserving.contentSha256(), FrontierRulesets.withoutLogFuel(reserving, profile).contentSha256(),
                FrontierRulesets.withStagedReserves(reserving, profile).contentSha256(),
                FrontierRulesets.withHarvestLots(reserving, profile).contentSha256(),
                FrontierRulesets.withHarvestLots(FrontierRulesets.withStagedReserves(reserving, profile), profile).contentSha256(),
                renewing.contentSha256(), clearing.contentSha256(), worked.contentSha256(),
                FrontierRulesets.withCommonWork(worked, profile).contentSha256(),
                FrontierRulesets.withRest(FrontierRulesets.withCommonWork(worked, profile), profile).contentSha256(),
                FrontierRulesets.withNightPeople(FrontierRulesets.withRest(FrontierRulesets.withCommonWork(worked, profile), profile), profile).contentSha256(),
                FrontierRulesets.withSownFields(FrontierRulesets.withNightPeople(FrontierRulesets.withRest(FrontierRulesets.withCommonWork(worked, profile), profile), profile), profile).contentSha256())
                .contains(rules.contentSha256()))
            throw new IllegalArgumentException("rules change more than the tools and their repair, founding supplies, fuels, reserves, collection lots, foliage clearing, crew sizes, mining lots and work choice of this foundation");
    }

    static SettlementFoundation open(Path root) throws IOException {
        var marker = contents(root.resolve("manifest.json"), 65536);
        var fields = JsonParser.parseString(new String(marker, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        if (!fields.has("producer") || !fields.has("receiptSha256")) throw new IOException("missing producer declaration");
        var bytes = contents(root.resolve(BINARY), LIMIT);
        var inventory = contents(root.resolve("opening.json"), 32 * 1024 * 1024);
        var state = new SettlementFoundation(FrontierGenesisCodec.decode(bytes));
        var expected = header(state, fields.get("producer").getAsString(), fields.get("receiptSha256").getAsString(), bytes, inventory);
        if (!Arrays.equals(marker, encode(expected)))
            throw new IllegalArgumentException("different foundation declaration or file hashes");
        if (!Arrays.equals(inventory, encode(state.declaration())))
            throw new IllegalArgumentException("opening state differs from production genesis");
        return state;
    }
}
