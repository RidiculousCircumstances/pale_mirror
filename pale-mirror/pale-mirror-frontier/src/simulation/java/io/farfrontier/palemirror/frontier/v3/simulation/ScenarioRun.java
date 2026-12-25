package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.navigation.nativekernel.NativeNavigationKernel;
import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

final class ScenarioRun {
    static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final int MAX_BYTES = 64 * 1024;

    record Scenario(String profile, String rules, long seed, long startTick, int resident, String digest, int settlement) {
        static Scenario read(Path input) throws IOException {
            if (!Files.isRegularFile(input) || Files.size(input) > MAX_BYTES)
                throw new IOException("expected a scenario up to 64 KiB");
            var bytes = Files.readAllBytes(input);
            JsonObject root = new JsonObject();
            try (var json = new com.google.gson.stream.JsonReader(new StringReader(
                    new String(bytes, java.nio.charset.StandardCharsets.UTF_8)))) {
                json.setStrictness(Strictness.STRICT);
                json.beginObject();
                while (json.hasNext()) {
                    var name = json.nextName();
                    if (root.has(name)) throw new IOException("duplicate scenario field " + name);
                    root.add(name, JsonParser.parseReader(json));
                }
                json.endObject();
                if (json.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) throw new IOException("trailing input");
            } catch (IllegalStateException invalid) {
                throw new IOException("expected scenario object", invalid);
            }
            var fields = new TreeSet<>(Set.of("schema", "profile", "rules", "seed", "startTick", "resident"));
            long version = number(root, "schema");
            if (version == 3) fields.remove("resident");
            else if (version == 2) fields.add("settlement");
            else if (version != 1) throw new IllegalArgumentException("unsupported scenario schema");
            if (!root.keySet().equals(fields)) throw new IllegalArgumentException("unexpected or missing fields in scenario");
            int town = version != 2 ? 0 : Math.toIntExact(number(root, "settlement"));
            if (town < 0) throw new IllegalArgumentException("negative settlement position");
            for (String key : List.of("rules", "profile"))
                if (!root.get(key).isJsonPrimitive() || !root.getAsJsonPrimitive(key).isString())
                    throw new IllegalArgumentException("expected string " + key);
            String profile = root.get("profile").getAsString();
            if (version == 3 && !profile.equals("settlement"))
                throw new IllegalArgumentException("scenario 3 expects settlement");
            if (version != 3 && !Set.of("nutrition-clock", "workshop", "workshop-plain", "workshop-thin", "workshop-harvest", "workshop-cycle", "workshop-carpentry", "workshop-continuous", "workshop-timber", "workshop-stocked", "workshop-fit", "workshop-no-pick").contains(profile)) throw new UnsupportedOperationException(profile);
            long start = number(root, "startTick");
            if (start != 0) throw new UnsupportedOperationException("fresh clock must start at genesis");
            return new Scenario(profile, root.get("rules").getAsString(), number(root, "seed"), start,
                    version == 3 ? -1 : Math.toIntExact(number(root, "resident")), sha(bytes), town);
        }

        private static long number(JsonObject root, String key) {
            if (!root.get(key).isJsonPrimitive()) throw new IllegalArgumentException("expected scalar " + key);
            var value = root.getAsJsonPrimitive(key);
            if (!value.isNumber()) throw new IllegalArgumentException("expected numeric " + key);
            return value.getAsBigDecimal().longValueExact();
        }
    }

    static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException invalidJdk) { throw new AssertionError(invalidJdk); }
    }

    static void createOutput(Path target) throws IOException {
        checkTarget(target);
        Files.createDirectory(target);
    }

    static void checkTarget(Path target) throws IOException {
        for (Path path = target; path != null; path = path.getParent())
            if (Files.isRegularFile(path.resolve("level.dat")) || Files.isRegularFile(path.resolve("server.properties")))
                throw new IllegalArgumentException("runtime and world paths cannot receive experiments");
        var parent = target.getParent();
        if (parent == null) throw new IllegalArgumentException("missing output parent");
        Files.createDirectories(parent);
    }

    static int execute(String action, Map<String, String> options, PrintStream output) throws IOException {
        RunCheckpoint restore = null;
        if (action.equals("resume")) {
            if (!options.containsKey("checkpoint") || options.containsKey("scenario"))
                throw new IllegalArgumentException("resume requires --checkpoint and its original scenario");
            var directory = RunCheckpoint.resolve(Path.of(options.get("checkpoint")));
            if (!Files.isRegularFile(directory.resolve("scenario.json"), LinkOption.NOFOLLOW_LINKS))
                throw new IllegalArgumentException("checkpoint lacks its own scenario");
            restore = RunCheckpoint.read(directory);
            options = new TreeMap<>(options);
            options.remove("checkpoint");
            options.put("scenario", directory.resolve("scenario.json").toString());
        } else if (!action.equals("validate") && !action.equals("run")) throw new UnsupportedOperationException(action);
        if (options.containsKey("snapshot")) {
            if (action.equals("validate") && options.containsKey("scenario")) return StoppedPackage.validate(options, output);
            throw new UnsupportedOperationException("owner snapshot execution needs a complete boundary");
        }
        if (!options.containsKey("scenario")) throw new IllegalArgumentException("--scenario required");
        var scenario = Scenario.read(Path.of(options.get("scenario")));
        if (scenario.profile().equals("settlement")) return SettlementRun.execute(action, options, scenario, output);
        if (options.containsKey("foundation")) throw new IllegalArgumentException("only settlement accepts --foundation");
        if (restore != null && (!scenario.equals(restore.scenario()) || !scenario.profile().equals("workshop-continuous")))
            throw new IllegalArgumentException("checkpoint scenario mismatch");
        String mode = options.getOrDefault("mode", "tick");
        if (!mode.equals("tick") && (!scenario.profile().equals("workshop-continuous")
                || !Set.of("event", "shadow").contains(mode)))
            throw new UnsupportedOperationException("unverified driver for this scenario");
        int grants = Integer.parseInt(options.getOrDefault("opening-visits",
                restore == null ? "1" : Integer.toString(restore.openingVisits())));
        if (!Set.of(1, 8).contains(grants) || restore != null && grants != restore.openingVisits()
                || options.containsKey("opening-visits") && !scenario.profile().startsWith("workshop"))
            throw new IllegalArgumentException("opening visits must be 1 or 8 and match the workshop checkpoint");
        String journal = options.getOrDefault("journal", "full");
        if (!Set.of("full", "tail", "totals").contains(journal) || options.containsKey("journal") && !scenario.profile().startsWith("workshop"))
            throw new IllegalArgumentException("workshop journal must be full, tail or totals");
        boolean inspect = action.equals("validate");
        if (inspect && options.size() != 1) throw new IllegalArgumentException("validate expects only --scenario");
        if (!inspect && !(options.containsKey("out") && options.containsKey("ticks") != options.containsKey("days")
                && Set.of("scenario", "ticks", "days", "mode", "out", "journal", "opening-visits", "checkpoint-every").containsAll(options.keySet())))
            throw new IllegalArgumentException("expected --scenario, --mode tick, --ticks or --days, --out");
        var rules = FrontierRulesets.installed(scenario.rules());
        if (scenario.settlement() > 0 && !scenario.profile().equals("workshop-continuous"))
            throw new UnsupportedOperationException("the selected home needs the isolated continuous profile");
        boolean quarry = scenario.profile().startsWith("workshop");
        boolean carpentry = Set.of("workshop-carpentry", "workshop-continuous").contains(scenario.profile());
        boolean timber = carpentry || scenario.profile().equals("workshop-timber") || scenario.profile().equals("workshop-cycle");
        boolean harvest = timber || scenario.profile().equals("workshop-harvest");
        boolean emptyGranary = harvest || scenario.profile().equals("workshop-thin");
        boolean authored = emptyGranary || scenario.profile().equals("workshop-plain");
        if (authored && (!rules.id().equals("frontier-v3-natural-twelve-r43") || scenario.resident() != 0
                || scenario.seed() != rules.genesis().natural().orElseThrow().seed()))
            throw new UnsupportedOperationException("authored plain needs its exact repair profile, seed and first worker");
        if (quarry && !authored && (scenario.seed() != 140 || scenario.resident() != 0 || !rules.equals(FrontierRulesets.production())))
            throw new UnsupportedOperationException("the authored workshop requires the flat production profile, seed 140 and resident index 0");
        if (!authored && rules.genesis().natural().isPresent())
            throw new UnsupportedOperationException("a natural site requires surveyed terrain; uniform ground refused");
        try {
            NativeNavigationKernel.shared();
        } catch (LinkageError missing) {
            var detail = missing.getCause() == null ? missing : missing.getCause();
            throw new UnsupportedOperationException("native navigation unavailable: " + detail.getMessage(), missing);
        }
        var world = authored ? AuthoredTerrain.plain(rules, timber, scenario.settlement()) : FrontierBootstrapper.create(new WorldId("offline:economy"), scenario.seed(), rules);
        var home = world.settlements().get(scenario.settlement());
        if (scenario.resident() < 0 || scenario.resident() >= home.residents().size())
            throw new IllegalArgumentException("unknown resident position");
        var person = HumanPopulation.initialProfile(world, home.residents().get(scenario.resident()), scenario.resident());
        var workshop = authored ? new WorkshopMap(world, 0, false, true, emptyGranary, harvest ? 3 : 1, timber, carpentry, scenario.settlement()) : quarry ? new WorkshopMap(scenario.profile().equals("workshop-stocked") ? 1 : 0,
                scenario.profile().equals("workshop-fit"), !scenario.profile().equals("workshop-no-pick")) : null;
        if (inspect) {
            output.println("VALID " + scenario.profile() + " " + scenario.digest());
            return 0;
        }
        long ticks = options.containsKey("ticks") ? Long.parseLong(options.get("ticks"))
                : Math.multiplyExact(Long.parseLong(options.get("days")), rules.residentLife().dayTicks());
        long end = Math.addExact(restore == null ? scenario.startTick() : restore.tick(), ticks);
        if (ticks < 1 || end > 100_000_000L) throw new IllegalArgumentException("invalid run length");
        long interval = Long.parseLong(options.getOrDefault("checkpoint-every", "0"));
        if (options.containsKey("checkpoint-every") && (interval < 1 || interval > 100_000_000L
                || !scenario.profile().equals("workshop-continuous")
                || (end - 1) / interval - (end - ticks) / interval > 64))
            throw new IllegalArgumentException("expected a positive workshop checkpoint interval with at most 64 intermediate boundaries");
        var target = Path.of(options.get("out")).toAbsolutePath().normalize();
        createOutput(target);
        if (workshop != null) return WorkshopProbe.run(workshop, scenario, end, target, output, restore, Path.of(options.get("scenario")), mode, PublicationJournal.Mode.valueOf(journal.toUpperCase(Locale.ROOT)), grants, interval);
        return NutritionProbe.run(world, person, scenario, end, target, output);
    }
}
