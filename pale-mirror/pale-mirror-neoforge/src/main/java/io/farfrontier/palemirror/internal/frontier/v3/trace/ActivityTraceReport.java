package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import jdk.jfr.consumer.*;

/** Offline bounded analysis. Observation intervals stay separate by component; they are not CPU time. */
public final class ActivityTraceReport {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Gson LINES = new Gson();
    private static final int MAX_EVENTS = 100_000, MAX_STATES = 30_000;
    private ActivityTraceReport() { }
    private record State(Instant at, long sequence, long tick, String phase) { }
    public static JsonObject write(Path input) throws IOException { return write(input, MAX_EVENTS); }
    private record Window(long available, long minimumSequence) { }
    private record CaptureIdentity(String capture, String incarnation, String world) { }
    /** Pick a bounded newest-sequence window, independent of JFR thread flush order.
     * Keep only sequence numbers in memory; the second pass streams actual facts. */
    private static Window window(Path input, int limit) throws IOException {
        var newest = new PriorityQueue<Long>(); long available = 0;
        CaptureIdentity identity = null;
        try (var recording = new RecordingFile(input)) {
            while (recording.hasMoreEvents()) {
                var event = recording.readEvent();
                if (!event.getEventType().getName().equals("pale_mirror.ResidentActivity")) continue;
                if (event.getInt("schema") != 1) throw new IOException("unsupported activity trace schema");
                var current = new CaptureIdentity(event.getString("capture"), event.getString("incarnation"), event.getString("world"));
                if (identity == null) identity = current;
                else if (!identity.equals(current)) throw new IOException("mixed activity capture identities");
                available++; long sequence = event.getLong("sequence");
                if (newest.size() < limit) newest.add(sequence);
                else if (sequence > newest.peek()) { newest.poll(); newest.add(sequence); }
            }
        }
        return new Window(available, available > limit ? newest.element() : Long.MIN_VALUE);
    }
    static JsonObject write(Path input, int eventLimit) throws IOException {
        if (eventLimit < 2 || eventLimit > MAX_EVENTS) throw new IllegalArgumentException("invalid activity report event window");
        if (Files.size(input) > 256L * 1024 * 1024) throw new IOException("activity recording exceeds supported256MiB");
        var window = window(input, eventLimit);
        var summary = new JsonObject(); var counts = new TreeMap<String, Long>(); var delivered = new TreeMap<String, Long>();
        var timeline = new ArrayList<String>();
        var causality = new ActivityCausalGraph();
        var histories = new TreeMap<String, List<State>>(); var seen = new HashMap<String,String>(); var sequences = new HashSet<Long>();
        var captures = new HashSet<String>(); var identities = new HashSet<String>();
        long firstSequence=Long.MAX_VALUE,lastSequence=0,events=0,loss=0,duplicates=0,conflicts=0,errors=0,evictions=0;
        boolean start=false,end=false,statesTruncated=false,limitReached=false; int states=0;
        var settlements = new TreeSet<String>();
        Instant first=null,last=null;
        Path streamFile=Path.of(input+".events.jsonl"), partial=Path.of(streamFile+".partial");
        try(var recording=new RecordingFile(input);var output=Files.newBufferedWriter(partial)) {
            while(recording.hasMoreEvents()) {
                var e=recording.readEvent();var name=e.getEventType().getName();
                if(name.equals("jdk.DataLoss")){loss++;continue;}
                if(!name.equals("pale_mirror.ResidentActivity"))continue;
                if (e.getLong("sequence") < window.minimumSequence()) continue;
                if (++events > eventLimit) throw new IOException("duplicate sequences exceed activity report window");
                if(e.getInt("schema")!=1)throw new IOException("unsupported activity trace schema");
                captures.add(e.getString("capture"));identities.add(e.getString("incarnation")+"/"+e.getString("world"));
                settlements.add(e.getString("settlement"));
                if(captures.size()!=1 || identities.size()!=1)throw new IOException("mixed activity capture identities");
                long sequence=e.getLong("sequence");if(!sequences.add(sequence))throw new IOException("duplicate trace sequence");
                firstSequence=Math.min(firstSequence,sequence);lastSequence=Math.max(lastSequence,sequence);
                var at=e.getStartTime();if(first==null || at.isBefore(first))first=at;if(last==null || at.isAfter(last))last=at;
                String component=e.getString("component"),kind=e.getString("kind"),phase=e.getString("phase"),actor=e.getString("actor");
                var facts=JsonParser.parseString(e.getString("facts")).getAsJsonObject();
                var row=new JsonObject();row.addProperty("at",at.toString());
                for(String field:List.of("capture","world","incarnation","settlement","actor","execution","activity","component","kind","phase","reason","reference","mode"))row.addProperty(field,e.getString(field));
                for(String field:List.of("sequence","tick","revision","generation"))row.addProperty(field,e.getLong(field));row.add("facts",facts);
                output.write(LINES.toJson(row));output.newLine();
                if (!kind.equals("SAMPLE") && timeline.size() < 10_000) timeline.add(at+" tick="+e.getLong("tick")+" "+actor+" "+e.getString("activity")
                        +" "+component+" "+kind+" "+phase+" "+e.getString("reason")+" "+e.getString("mode")+" "+facts);
                if(kind.equals("CAPTURE")) {
                    start|=phase.equals("START");end|=phase.equals("END");
                    if(phase.equals("END")){errors+=facts.get("errors").getAsLong();evictions=facts.get("evictedKeys").getAsLong();
                        limitReached |= facts.has("limitReached") && facts.get("limitReached").getAsBoolean();}
                    if(phase.equals("SAMPLE_FAILED"))errors++;
                    continue;
                }
                if(kind.equals("EVENT")) {
                    String key=e.getString("settlement")+"/"+actor+"/"+e.getString("execution")+"/"+e.getLong("generation")+"/"+component+"/"+e.getString("reference")+"/"+phase;
                    // Observer failures are individual diagnostics, not replayed
                    // business effects. Several failures may share a subject.
                    if (component.equals("capture")) key += "/" + sequence;
                    String payload=e.getString("reason")+"/"+e.getString("mode")+"/"+facts;
                    var prior=seen.putIfAbsent(key,payload);
                    if(prior!=null){duplicates++;if(!prior.equals(payload))conflicts++;continue;}
                    counts.merge(component+":"+phase+":"+e.getString("reason"),1L,Long::sum);
                    if(component.equals("transfer") && phase.equals("OWNER_CLOSED") && e.getString("reason").equals("APPLIED")
                            && facts.get("direction").getAsString().equals("PLACE"))delivered.merge(facts.get("item").getAsString(),facts.get("quantity").getAsLong(),Long::sum);
                }
                causality.accept(row);
                if(kind.equals("STATE") || kind.equals("SAMPLE") || kind.equals("DECISION")) {
                    if(states++>=MAX_STATES){statesTruncated=true;continue;}
                    String key=e.getString("settlement")+"/"+actor+"/"+e.getString("execution")+"/"+e.getLong("generation")+"/"+component+"/"+e.getString("reference");
                    histories.computeIfAbsent(key,unused->new ArrayList<>()).add(new State(at,sequence,e.getLong("tick"),phase+":"+e.getString("reason")));
                }
            }
        }
        if(events==0)throw new IOException("no activity events in recording");
        long missing=lastSequence-firstSequence+1-sequences.size();
        summary.addProperty("schema",1);summary.addProperty("capture",captures.iterator().next());summary.addProperty("identity",identities.iterator().next());
        summary.add("settlements", LINES.toJsonTree(settlements)); summary.addProperty("limitReached", limitReached);
        summary.addProperty("firstObservedAt",Objects.requireNonNull(first).toString());summary.addProperty("lastObservedAt",Objects.requireNonNull(last).toString());
        summary.addProperty("availableEvents",window.available()); summary.addProperty("eventWindowLimit",eventLimit);
        summary.addProperty("eventsTruncated",window.available()>events);
        summary.addProperty("events",events);summary.addProperty("containsStart",start);summary.addProperty("containsEnd",end);
        summary.addProperty("missingSequencesInsideWindow",missing);summary.addProperty("jfrDataLossEvents",loss);summary.addProperty("producerErrors",errors);
        summary.addProperty("dedupCacheEvictions",evictions);summary.addProperty("duplicateEffects",duplicates);summary.addProperty("conflictingEffects",conflicts);
        summary.addProperty("statesTruncated",statesTruncated);summary.addProperty("completeCapture",start&&end&&missing==0&&loss==0&&errors==0&&conflicts==0&&!statesTruncated&&!limitReached&&window.available()==events);
        summary.add("confirmedEvents",LINES.toJsonTree(counts));summary.add("confirmedPlacedItems",LINES.toJsonTree(delivered));
        var intervals=new JsonArray();
        for(var entry:histories.entrySet()) {
            var ordered=entry.getValue();ordered.sort(Comparator.comparing(State::at).thenComparingLong(State::sequence));
            var seconds=new TreeMap<String,Double>();long tickRegressions=0;
            for(int i=1;i<ordered.size();i++) {
                var before=ordered.get(i-1);var after=ordered.get(i);
                seconds.merge(before.phase(),Duration.between(before.at(),after.at()).toNanos()/1e9,Double::sum);
                if(before.tick()>=0 && after.tick()>=0 && after.tick()<before.tick())tickRegressions++;
            }
            var value=new JsonObject();value.addProperty("subject",entry.getKey());value.add("observedSecondsByPhase",LINES.toJsonTree(seconds));
            value.addProperty("lastObservedPhase",ordered.getLast().phase());value.addProperty("lastObservedTick",ordered.getLast().tick());
            value.addProperty("tickRegressions",tickRegressions);value.addProperty("leftAndRightCensored",true);intervals.add(value);
        }
        summary.add("componentObservations",intervals);
        var causalGraph = causality.finish(summary.get("completeCapture").getAsBoolean());
        summary.addProperty("causalGraphFile", input + ".causal.json");
        summary.add("causalCoverage", causalGraph.get("causalCoverage"));
        summary.addProperty("causalMissingOrigins", causalGraph.getAsJsonArray("missingOrigins").size());
        Files.move(partial,streamFile,StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(Path.of(input+".summary.json"),JSON.toJson(summary)+"\n");
        Files.writeString(Path.of(input+".causal.json"), JSON.toJson(causalGraph) + "\n");
        try(var text=Files.newBufferedWriter(Path.of(input+".txt"))) {
            text.write("Activity trace: "+summary.get("identity").getAsString()+"\nWindow: "+first+" — "+last+"\n");
            text.write("Full capture: "+summary.get("completeCapture")+"; events="+events+"; missing="+missing+"; JFR loss="+loss+"; errors="+errors+"\n");
            text.write("Causal graph: " + input + ".causal.json; coverage=" + summary.get("causalCoverage") + "; missing origins=" + summary.get("causalMissingOrigins") + "\n");
            text.write("Reported newest-sequence window: "+events+" of "+window.available()+" available activity events; limit="+eventLimit+"\n");
            text.write("A retained window or live dump can omit earlier history. STATE/SAMPLE are observations, not completed effects.\n");
            text.write("Confirmed events: "+counts+"\nConfirmed PLACE quantities: "+delivered+"\n");
            text.write("Intervals below are observed wall time, separate by component; they overlap and are not CPU measurements. Endpoints are censored.\n\n");
            for(var value:intervals)text.write(value+"\n");
            text.write("\nFirst 10000 changes/decisions/effects in recording order (full sequence is in JSONL):\n");
            for(var line:timeline) {text.write(line);text.newLine();}
            text.write("\nFull timeline and decision facts: "+streamFile.getFileName()+"\n");
        }
        return summary;
    }
    public static void main(String[] args) throws IOException {
        if(args.length!=1)throw new IllegalArgumentException("ActivityTraceReport recording.jfr");
        System.out.println(write(Path.of(args[0])));
    }
}
