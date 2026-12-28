package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceReplay;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningEvidence;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class SimulationMain {
    private SimulationMain() { }

    public static void main(String[] args) {
        int code = execute(args, System.out, System.err);
        if (code != 0) System.exit(code);
    }

    static int execute(String[] args, PrintStream out, PrintStream error) {
        try {
            if (args.length == 0) throw new IllegalArgumentException("expected replay, validate, run, batch, inspect, compare or resume");
            if ((args.length & 1) == 0) throw new IllegalArgumentException("every option needs a value");
            var options = new TreeMap<String, String>();
            for (int i = 1; i < args.length; i += 2) {
                if (!args[i].startsWith("--") || args[i + 1].isBlank()
                        || options.putIfAbsent(args[i].substring(2), args[i + 1]) != null)
                    throw new IllegalArgumentException("invalid or repeated option: " + args[i]);
            }
            if (args[0].equals("foundation")) return SettlementPackage.create(options, out);
            if (args[0].equals("refound")) return SettlementPackage.refound(options, out);
            if (args[0].equals("batch")) return PairedExperiment.execute(options, out);
            if (args[0].equals("compare")) return ExperimentComparison.compare(options, out);
            if (args[0].equals("inspect")) return OwnerArchive.inspect(options, out);
            if (args[0].equals("replay")) return replay(options, out);
            try (var knowledge = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.isolated()) {
                return ScenarioRun.execute(args[0], options, out);
            }
        } catch (UnsupportedOperationException unsupported) {
            error.println("UNSUPPORTED " + unsupported.getMessage());
            return 3;
        } catch (IOException | IllegalArgumentException | ArithmeticException | com.google.gson.JsonParseException invalid) {
            error.println("INCOMPATIBLE " + invalid.getMessage());
            invalid.printStackTrace(error);
            return 2;
        } catch (Exception failure) {
            error.println("INVARIANT " + failure);
            return 4;
        }
    }

    private static int replay(Map<String, String> options, PrintStream out) throws Exception {
        if (options.keySet().equals(Set.of("packet"))) {
            var report = ProductionChoiceReplay.replay(Path.of(options.get("packet")));
            out.println(ProductionChoiceJson.JSON.toJson(report));
            return Boolean.TRUE.equals(report.get("matched")) ? 0 : 6;
        }
        if (!options.containsKey("input") || !Set.of("input", "steps", "work").containsAll(options.keySet()))
            throw new IllegalArgumentException("replay expects --packet DIR or --input QUERY [--steps N] [--work N]");
        var input = ProductionChoiceJson.read(Path.of(options.get("input")));
        int budget = Integer.parseInt(options.getOrDefault("work", Integer.toString(input.workLimit())));
        var reviewed = ProductionPlanningEvidence.review(input.query(), budget, Integer.parseInt(options.getOrDefault("steps", "4096")));
        var result = reviewed.replay();
        var facts = new LinkedHashMap<String, Object>();
        facts.put("mode", "replay");
        facts.put("kind", input.kind());
        facts.put("work", budget);
        facts.put("complete", result.complete());
        facts.put("steps", result.steps());
        facts.put("next", result.nextPhase());
        facts.put("comparisons", reviewed.probes().size());
        facts.put("witness", result.result() == null ? 0 : ProductionPlanningEvidence.selectedWitnessQueries(result.result()).size());
        facts.put("result", ProductionChoiceJson.semantic(result.result()));
        out.println(ProductionChoiceJson.JSON.toJson(facts));
        return result.complete() ? 0 : 5;
    }
}
