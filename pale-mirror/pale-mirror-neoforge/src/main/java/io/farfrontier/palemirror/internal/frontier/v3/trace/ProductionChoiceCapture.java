package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** One requested immutable calculation. Main-thread claim/binding/outcome never performs file I/O. */
public final class ProductionChoiceCapture implements ProductionPlanningContinuation.EvidenceSink {
    private static final int MAX_FILES = 256;
    private final Path directory;
    private final long maximumBytes;
    private final Map<String, Object> identity;
    private final long manifestReserve;
    private final long deadlineNanos;
    private final java.util.function.LongSupplier nanoTime;
    private final AtomicBoolean claimed = new AtomicBoolean(), closed = new AtomicBoolean();
    private final AtomicReference<Map<String, Object>> outcome = new AtomicReference<>();
    private final List<Map<String, Object>> files = new ArrayList<>();
    private volatile Map<String, Object> context = Map.of();
    private volatile Map<String, Object> proposal = Map.of();
    private volatile String calculation = "", failure = "", status = "ARMED", selectedMaterialQuery = "";
    private volatile long bytes;
    private volatile int count;
    private int queryInputs, queryOutputs;
    public ProductionChoiceCapture(Path directory, long maximumBytes) { this(directory, maximumBytes, Map.of()); }
    public ProductionChoiceCapture(Path directory, long maximumBytes, Map<String, Object> identity) {
        this(directory, maximumBytes, identity, Long.MAX_VALUE);
    }
    public ProductionChoiceCapture(Path directory, long maximumBytes, Map<String, Object> identity, long deadlineNanos) {
        this(directory, maximumBytes, identity, deadlineNanos, System::nanoTime);
    }
    ProductionChoiceCapture(Path directory, long maximumBytes, Map<String, Object> identity, long deadlineNanos,
            java.util.function.LongSupplier nanoTime) {
        if (maximumBytes < 1024 || maximumBytes > 64L * 1024 * 1024) throw new IllegalArgumentException("invalid choice evidence limit");
        this.directory = directory; this.maximumBytes = maximumBytes; this.identity = Map.copyOf(identity);
        manifestReserve = Math.min(256L * 1024, maximumBytes); this.deadlineNanos = deadlineNanos;
        this.nanoTime = Objects.requireNonNull(nanoTime);
    }
    public Path directory() { return directory; }
    public boolean claim(Map<String, Object> inputContext) {
        if (expired() || closed.get() || !claimed.compareAndSet(false, true)) return false;
        var data = new LinkedHashMap<String, Object>(identity); data.putAll(inputContext);
        context = Map.copyOf(data); status = "CLAIMED"; return true;
    }
    /** Scheduler returned empty: no worker can have observed this unbound sink. */
    public void releaseUnsubmitted() {
        if (calculation.isEmpty() && count == 0 && !closed.get()) {
            context = Map.of(); status = "ARMED"; claimed.set(false);
        }
    }
    /** No I/O or monitor acquisition: safe even while a worker is writing one bounded file. */
    public void close() { closed.set(true); }
    public void bind(String identity) {
        if (!claimed.get() || identity == null || identity.isBlank()) throw new IllegalStateException("unclaimed choice binding");
        if (!calculation.isEmpty() && !calculation.equals(identity)) throw new IllegalStateException("foreign choice binding");
        calculation = identity;
    }
    public boolean observes(String identity) { return !expired() && claimed.get() && calculation.equals(identity) && !closed.get(); }
    public void proposal(String identity, Map<String, Object> details) {
        if (observes(identity)) {
            proposal = Map.copyOf(details);
            selectedMaterialQuery = Objects.toString(details.get("materialQuery"), "");
        }
    }
    /** Called after a matching actual owner result, never to manufacture or submit that result. */
    public boolean outcome(String identity, Map<String, Object> actualOutcome) {
        if (!observes(identity) || !outcome.compareAndSet(null, Map.copyOf(actualOutcome))) return false;
        closed.set(true); status = "OUTCOME"; return true;
    }
    public Map<String, Object> status() {
        return Map.of("state", status, "calculation", calculation, "files", count, "bytes", bytes,
                "failure", failure, "directory", directory.toString(), "claimed", claimed.get());
    }
    private boolean expired() {
        if (deadlineNanos != Long.MAX_VALUE && nanoTime.getAsLong() - deadlineNanos >= 0) {
            close(); return true;
        }
        return false;
    }
    @Override public synchronized void accept(ProductionPlanningContinuation.Evidence evidence) {
        if (expired() || !claimed.get() || closed.get() || !failure.isEmpty()) return;
        try {
            String kind = ProductionPlanningEvidence.kind(evidence.query());
            if (kind.equals("UNSUPPORTED")) return;
            if (evidence.phase().equals("INPUT") || evidence.phase().equals("TRIAL_INPUT")) {
                retain("input-" + evidence.id() + ".json", new ProductionChoiceJson.Input(kind, evidence.workLimit(), evidence.query()),
                        Map.of("id", evidence.id(), "parent", evidence.parent(), "phase", evidence.phase(), "kind", kind));
                queryInputs++;
            } else {
                var data = new LinkedHashMap<String, Object>();
                data.put("id", evidence.id()); data.put("parent", evidence.parent()); data.put("phase", evidence.phase());
                data.put("step", evidence.step()); data.put("complete", evidence.complete()); data.put("workLimit", evidence.workLimit());
                data.put("result", evidence.result()); data.put("failure", evidence.failure());
                retain("result-" + evidence.id() + "-" + evidence.step() + "-" + count + ".json", data,
                        Map.of("id", evidence.id(), "parent", evidence.parent(), "phase", evidence.phase(), "step", evidence.step(), "kind", kind,
                                "selectedWitnessQueries", ProductionPlanningEvidence.selectedWitnessQueries(evidence.result())));
                queryOutputs++;
            }
        } catch (IOException | RuntimeException badEvidence) {
            failure = badEvidence.getClass().getSimpleName() + ":" + badEvidence.getMessage(); status = "INCOMPLETE";
        }
    }
    private void retain(String name, Object value, Map<String, Object> details) throws IOException {
        if (files.size() >= MAX_FILES || bytes >= maximumBytes - manifestReserve) throw new IOException("CHOICE_EVIDENCE_LIMIT");
        Path file = directory.resolve(name);
        try {
            ProductionChoiceJson.write(file, Math.min(ProductionChoiceJson.MAX_BYTES, maximumBytes - manifestReserve - bytes), value);
        } catch (IOException | RuntimeException failed) {
            var partial = Path.of(file + ".partial");
            if (Files.isRegularFile(partial)) bytes += Files.size(partial);
            throw failed;
        }
        long size = Files.size(file); bytes += size;
        var row = new TreeMap<String, Object>(details); row.put("file", name); row.put("bytes", size);
        try (var input = Files.newInputStream(file)) {
            row.put("sha256", HexFormat.of().formatHex(digest(input)));
        } catch (NoSuchAlgorithmException unavailable) { throw new IOException(unavailable); }
        files.add(Map.copyOf(row)); count = files.size();
    }
    private static byte[] digest(java.io.InputStream input) throws IOException, NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192]; int count;
        while ((count = input.read(buffer)) >= 0) digest.update(buffer, 0, count);
        return digest.digest();
    }
    private void retainFinal(String name, Object value, String phase) {
        try { retain(name, value, Map.of("phase", phase)); }
        catch (IOException | RuntimeException incomplete) {
            if (failure.isEmpty()) failure = incomplete.getClass().getSimpleName() + ":" + incomplete.getMessage();
        }
    }
    /** Runs on the existing diagnostic export worker. A late economic tail is never cancelled. */
    public synchronized Map<String, Object> finish(String reason) throws IOException {
        closed.set(true);
        // These independent immutable handoffs remain useful when another sidecar fails.
        // Every attempt still shares the same physical byte/file bound, including partials.
        retainFinal("context.json", context, "CONTEXT");
        retainFinal("proposal.json", proposal, "PROPOSAL");
        retainFinal("outcome.json", outcome.get() == null ? Map.of("missing", true) : outcome.get(), "OWNER_OUTCOME");
        var witnessRecords = files.stream().filter(row -> Set.of("CHECKPOINT", "RESULT").contains(row.get("phase")))
                .filter(row -> row.get("selectedWitnessQueries") instanceof Set<?> queries && queries.contains(selectedMaterialQuery))
                .map(row -> row.get("file")).toList();
        boolean complete = failure.isEmpty() && outcome.get() != null && !calculation.isBlank()
                && !selectedMaterialQuery.isBlank() && !witnessRecords.isEmpty() && queryInputs > 0 && queryOutputs > 0;
        var manifest = new TreeMap<String, Object>();
        manifest.put("schema", 1); manifest.put("calculation", calculation); manifest.put("termination", reason);
        manifest.put("complete", complete); manifest.put("failure", failure); manifest.put("bytes", bytes);
        manifest.put("files", List.copyOf(files)); manifest.put("claimed", claimed.get());
        manifest.put("selectedMaterialQuery", selectedMaterialQuery); manifest.put("witnessRecords", witnessRecords);
        manifest.put("queryInputs", queryInputs); manifest.put("queryOutputs", queryOutputs);
        manifest.put("calculationTailMayContinue", outcome.get() != null);
        ProductionChoiceJson.write(directory.resolve("manifest.json"), manifestReserve, manifest);
        status = complete ? "SAVED" : "SAVED_INCOMPLETE";
        return manifest;
    }
}
