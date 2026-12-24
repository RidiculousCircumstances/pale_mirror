package io.farfrontier.palemirror.frontier.v3.simulation;

import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** The household projection can be carried back to a sample only when every
 * resident's nutrition account was already current there. Never run a future
 * meal or a revision of the world to fill a missing observation. */
final class HouseholdReading {
    private HouseholdReading() { }

    static Map<String, Object> compare(Collection<Object> projections, FrontierBootstrap world, UUID incarnation,
            long boundary, Path input) throws IOException {
        if (Files.size(input) > 16L * 1024 * 1024) throw new IllegalArgumentException("oversized meal observation");
        var bundle = JsonParser.parseString(Files.readString(input)).getAsJsonObject();
        if (!bundle.keySet().equals(Set.of("incarnation", "sample"))
                || !bundle.get("incarnation").getAsString().equals(incarnation.toString()))
            throw new IllegalArgumentException("different meal observation identity");
        var sample = bundle.getAsJsonObject("sample");
        long tick = sample.get("tick").getAsLong();
        if (tick < 0 || tick > boundary || !sample.get("kind").getAsString().equals("snapshot"))
            throw new IllegalArgumentException("meal observation outside the retained clock");
        var homes = new TreeMap<String, SettlementActivityState>();
        var people = new TreeMap<String, ResidentAuthorityState>();
        for (var state : projections) {
            if (state instanceof ResidentAuthorityState worker) people.put(worker.owner().subject().value(), worker);
            if (state instanceof SettlementActivityState home) homes.put(home.owner().subject().value(), home);
        }
        var checks = new TreeMap<String, Object>();
        var report = new TreeMap<String, Object>();
        for (var row : sample.getAsJsonArray("settlements")) {
            var town = row.getAsJsonObject();
            var id = town.get("id").getAsString();
            var household = homes.get(id);
            if (household == null || checks.containsKey(id)) throw new IllegalArgumentException("duplicate or foreign household");
            var progress = town.getAsJsonObject("mealProgress");
            if (!progress.get("observed").getAsBoolean()) throw new UnsupportedOperationException("unpublished server household");
            long hungry = 0, empty = 0, meals = 0, consumers = 0;
            var life = world.ruleset().residentLife();
            for (var entry : household.people().entrySet()) {
                var member = people.get(entry.getKey().value());
                var fact = entry.getValue();
                if (member == null || member.profile().isEmpty() || !member.alive() || fact.nutrition().lastEvaluatedTick() > tick)
                    throw new UnsupportedOperationException("no unchanged nutrition basis for " + entry.getKey().value());
                var rate = member.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
                var current = fact.nutrition().accrueThrough(tick, life, rate);
                if (current.wantsFood(life)) hungry++;
                if (current.satietyUnits() == 0) empty++;
                meals += fact.mealsConsumed();
                if (fact.mealsConsumed() > 0) consumers++;
            }
            var values = Map.of("wantsFood", hungry, "zeroSatiety", empty, "mealsConsumed", meals, "uniqueConsumers", consumers);
            for (var field : new TreeSet<>(values.keySet())) {
                long seen = progress.get(field).getAsLong();
                if (seen != values.get(field)) {
                    report.putIfAbsent("firstDifference", Map.of("settlement", id, "tick", tick,
                            "field", field, "published", seen, "recomputed", values.get(field)));
                }
            }
            checks.put(id, values);
        }
        if (!homes.keySet().equals(checks.keySet())) throw new IllegalArgumentException("omitted household measurement");
        report.put("observedAt", tick);
        report.put("throughBarrier", boundary);
        report.put("metrics", checks);
        report.put("status", report.containsKey("firstDifference") ? "DIVERGED" : "MATCHED");
        return report;
    }
}
