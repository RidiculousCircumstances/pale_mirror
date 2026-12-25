package io.farfrontier.palemirror.frontier.v3.simulation;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Ordered semantic publications are compared before aggregate balances. */
final class ExperimentComparison {
    private ExperimentComparison() { }

    private record Window(Path root, JsonObject facts, RunCheckpoint barrier) {
        static Window open(Path root) throws IOException {
            var facts = JsonParser.parseString(Files.readString(root.resolve("manifest.json"))).getAsJsonObject();
            for (var key : List.of("scenario", "revision", "policySha256", "geometry", "endExclusive",
                    "calendarDayTicks", "status", "traceSha256", "clock", "openingVisits", "replayedPrefixTicks", "journal", "retainedPublications", "exportedSha256"))
                if (!facts.has(key) || facts.get(key).isJsonNull())
                    throw new IllegalArgumentException("missing comparison input " + key);
            if (!Set.of("full", "tail", "totals").contains(facts.get("journal").getAsString()))
                throw new IllegalArgumentException("unknown journal policy");
            if (!facts.get("status").getAsString().equals("WINDOW_ENDED"))
                throw new IllegalArgumentException("exact comparison requires a completed window");
            long date = facts.get("endExclusive").getAsLong();
            long day = facts.get("calendarDayTicks").getAsLong();
            String name = date % day == 0 ? "day-" + date / day : "tick-" + date;
            var folder = root.resolve("checkpoints").resolve(name);
            var state = RunCheckpoint.read(folder);
            if (state.openingVisits() != facts.get("openingVisits").getAsInt() || state.tick() != date || !state.scenario().equals(ScenarioRun.Scenario.read(folder.resolve("scenario.json")))
                    || !state.events().equals(facts.get("traceSha256").getAsString())
                    || !state.geometry().equals(facts.get("geometry").getAsString())
                    || !state.revision().equals(facts.get("revision").getAsString())
                    || !state.policy().equals(facts.get("policySha256").getAsString())
                    || !ScenarioRun.JSON.toJsonTree(state.scenario()).equals(facts.get("scenario")))
                throw new IllegalArgumentException("manifest and boundary describe different experiments");
            return new Window(root, facts, state);
        }

        JsonObject common() {
            var invariant = facts.deepCopy();
            for (var key : List.of("clock", "replayedPrefixTicks", "traceSha256", "journal", "retainedPublications", "exportedSha256")) invariant.remove(key);
            return invariant;
        }
    }

    private record Difference(String file, long row, String left, String right, String previousCommon) {
        Cause earliest() {
            if (!file.endsWith(".jsonl")) return null;
            var a = Cause.read(left);
            var b = Cause.read(right);
            if (a == null) return b;
            if (b == null) return a;
            return b.precedes(a) ? b : a;
        }

        String category() {
            return switch (file) {
                case "events.jsonl" -> "publication";
                case "decisions.jsonl" -> "planning";
                case "stock-receipts.jsonl" -> "stock-custody";
                case "daily.csv" -> "resident-time";
                case "tools.csv" -> "tool-history";
                case "flows.csv" -> "material-balance";
                case "checkpoint.json" -> "owner-boundary";
                case "manifest.json" -> "run-metadata";
                default -> throw new IllegalArgumentException("unknown experiment artifact " + file);
            };
        }
    }

    record Cause(long tick, String owner, String action, int turn, TurnQueue.Lane lane, long sequence, long parent) {
        boolean precedes(Cause other) {
            if (tick != other.tick) return tick < other.tick;
            // Stock receipts carry producer sequences, not scheduler ordinals.
            // A same-tick tie without a dispatch retains the earlier primary journal.
            if (turn < 0 || other.turn < 0) return false;
            if (turn != other.turn) return turn < other.turn;
            var rank = lane.compareTo(other.lane);
            return rank == 0 ? sequence < other.sequence : rank < 0;
        }

        static Cause read(String text) {
            if (text == null) return null;
            try {
                var row = JsonParser.parseString(text).getAsJsonObject();
                var dispatch = row.has("dispatch") ? row.get("dispatch").getAsJsonObject() : null;
                if (dispatch == null) {
                    if (!row.has("producer") || !row.has("operation")) return null;
                    return new Cause(row.get("tick").getAsLong(), row.get("producer").getAsString(),
                            row.get("operation").getAsString(), -1, null, row.get("sequence").getAsLong(), -1);
                }
                if (!dispatch.has("tick") || !dispatch.has("endpoint") || !dispatch.has("lane")
                        || !dispatch.has("turn") || !dispatch.has("sequence") || !dispatch.has("parent")) return null;
                var action = row.has("command") ? row.get("command") : row.get("outcome");
                return new Cause(dispatch.get("tick").getAsLong(), dispatch.get("endpoint").getAsString(),
                        action == null ? "" : action.getAsString(), dispatch.get("turn").getAsInt(),
                        TurnQueue.Lane.valueOf(dispatch.get("lane").getAsString()), dispatch.get("sequence").getAsLong(), dispatch.get("parent").getAsLong());
            } catch (JsonParseException | IllegalStateException | IllegalArgumentException ex) {
                // A malformed line is still a difference. Preserve the original witnesses.
                return null;
            }
        }
    }

    private static Difference rows(Path left, Path right, String file) throws IOException {
        try (var reference = Files.newBufferedReader(left.resolve(file));
             var candidate = Files.newBufferedReader(right.resolve(file))) {
            String previous = null;
            for (long row = 1; ; row++) {
                var a = reference.readLine();
                var b = candidate.readLine();
                if (!Objects.equals(a, b)) return new Difference(file, row, a, b, previous);
                if (a == null) return null;
                previous = a;
            }
        }
    }

    static String digest(Path file) throws IOException {
        try {
            var checksum = java.security.MessageDigest.getInstance("SHA-256");
            try (var input = new java.security.DigestInputStream(Files.newInputStream(file), checksum)) {
                input.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(checksum.digest());
        } catch (java.security.NoSuchAlgorithmException invalidJdk) {
            throw new AssertionError(invalidJdk);
        }
    }

    private static Difference difference(Window left, Window right) throws IOException {
        for (var key : List.of("revision", "scenario", "policySha256", "geometry", "calendarDayTicks", "endExclusive"))
            if (!left.facts.get(key).equals(right.facts.get(key)))
                throw new IllegalArgumentException("unpaired experiment input " + key);
        boolean compact = false;
        for (var side : List.of(left, right)) {
            if (!side.facts.get("journal").getAsString().equals("full")) {
                compact = true;
                if (!side.facts.get("exportedSha256").getAsString().equals(digest(side.root.resolve("events.jsonl"))))
                    throw new IllegalArgumentException("compact journal changed since capture");
            }
        }
        if (compact && !left.barrier.events().equals(right.barrier.events()))
            throw new UnsupportedOperationException("different publication digests require replay with --journal full");
        return firstObservable(left, right, compact, false);
    }

    private static Difference firstObservable(Window left, Window right, boolean compact, boolean economy) throws IOException {
        Difference earliest = null;
        Cause boundary = null;
        for (var file : List.of("decisions.jsonl", "events.jsonl", "stock-receipts.jsonl", "flows.csv", "tools.csv", "daily.csv")) {
            if (compact && file.equals("events.jsonl")) continue;
            var first = rows(left.root, right.root, file);
            if (first == null) continue;
            var candidate = first.earliest();
            if (earliest == null || candidate != null && boundary != null && candidate.precedes(boundary)) {
                earliest = first;
                boundary = candidate;
            }
        }
        if (earliest != null && !economy) return earliest;
        for (var side : List.of(left, right)) {
            if ((side.facts.get("journal").getAsString().equals("full")
                    && !side.barrier.events().equals(digest(side.root.resolve("events.jsonl"))))
                    || !side.barrier.decisions().equals(digest(side.root.resolve("decisions.jsonl")))
                    || !side.barrier.receipts().equals(digest(side.root.resolve("stock-receipts.jsonl")))
                    || !side.barrier.flows().equals(digest(side.root.resolve("flows.csv")))
                    || !side.barrier.tools().equals(digest(side.root.resolve("tools.csv")))
                    || !side.barrier.calendar().equals(digest(side.root.resolve("daily.csv"))))
                throw new IllegalArgumentException("trace or calendar has changed since capture");
        }
        if (economy) return earliest;
        if (!left.barrier.equals(right.barrier))
            return new Difference("checkpoint.json", 1, ScenarioRun.JSON.toJson(left.barrier), ScenarioRun.JSON.toJson(right.barrier), null);
        if (!left.common().equals(right.common()))
            return new Difference("manifest.json", 1, left.common().toString(), right.common().toString(), null);
        return null;
    }

    private static Map<String, Object> economicReport(Window side) throws IOException {
        var length = side.facts.get("calendarDayTicks").getAsLong();
        var calendar = side.root.resolve("daily.csv");
        if (!side.barrier.calendar().equals(digest(calendar))) throw new IllegalArgumentException("altered day book");
        var report = EconomicWindow.schedule(calendar, side.barrier.tick(), length);
        return Map.of("source", side.barrier.revision(), "clock", side.facts.get("clock").getAsString(),
                "openingVisits", side.barrier.openingVisits(),
                "windows", report.windows(), "lastThreeCalendarDays", report.lastThree());
    }

    static int compare(Map<String, String> options, PrintStream out) throws IOException {
        if (!options.keySet().equals(Set.of("left", "right", "policy")))
            throw new IllegalArgumentException("compare expects --left DIR --right DIR --policy exact|economy");
        if (!Set.of("exact", "economy").contains(options.get("policy"))) throw new UnsupportedOperationException("unverified comparison policy");
        var left = Window.open(Path.of(options.get("left")));
        var right = Window.open(Path.of(options.get("right")));
        if (options.get("policy").equals("economy")) {
            for (var key : List.of("scenario", "geometry", "calendarDayTicks", "policySha256", "endExclusive",
                    "openingWorkers", "openingTools", "openingLots", "dailyBasis", "scope"))
                if (!left.facts.has(key) || !left.facts.get(key).equals(right.facts.get(key)))
                    throw new IllegalArgumentException("unpaired economic input " + key);
            var report = new TreeMap<String, Object>();
            report.put("policy", "economy");
            report.put("left", economicReport(left));
            report.put("right", economicReport(right));
            report.put("grantInterpretation", "authority held; active work not classified");
            boolean compact = !left.facts.get("journal").getAsString().equals("full")
                    || !right.facts.get("journal").getAsString().equals("full");
            if (compact && !left.barrier.events().equals(right.barrier.events())) {
                report.put("publicationComparison", "FULL_JOURNAL_REQUIRED");
            } else {
                // Different revisions and solver budgets are intentional here.
                // A trace delta locates a difference even when the day books agree.
                var delta = firstObservable(left, right, compact, true);
                report.put("publicationComparison", delta == null ? "AGREE" : "DIFFER");
                if (delta != null) {
                    report.put("category", delta.category());
                    report.put("firstDifference", delta);
                    if (delta.earliest() != null) report.put("firstBoundary", delta.earliest());
                }
            }
            out.println(ScenarioRun.JSON.toJson(report));
            return 0;
        }
        var first = difference(left, right);
        var report = new TreeMap<String, Object>();
        report.put("policy", "exact");
        report.put("matched", first == null);
        report.put("differences", first == null ? List.of() : List.of(first));
        if (first == null) report.put("throughExclusive", left.barrier.tick());
        else {
            report.put("category", first.category());
            report.put("commonRowsInFile", first.row() - 1);
            if (first.earliest() != null) report.put("firstBoundary", first.earliest());
            report.put("leftSource", left.root.toString());
            report.put("rightSource", right.root.toString());
            report.put("scenario", left.barrier.scenario());
            report.put("revision", left.barrier.revision());
        }
        out.println(ScenarioRun.JSON.toJson(report));
        return first == null ? 0 : 6;
    }
}
