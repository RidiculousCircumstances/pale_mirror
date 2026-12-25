package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningEvidence;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import java.io.*;
import java.lang.reflect.ParameterizedType;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Version-local immutable query evidence, streamed with a hard file bound. Not a save format. */
public final class ProductionChoiceJson {
    public static final long MAX_BYTES = 32L * 1024 * 1024;
    private ProductionChoiceJson() { }
    public static final Gson JSON = new GsonBuilder().serializeNulls().enableComplexMapKeySerialization()
            .registerTypeAdapterFactory(new Optionals())
            .registerTypeAdapter(OptionalInt.class, new TypeAdapter<OptionalInt>() {
                @Override public void write(JsonWriter out, OptionalInt value) throws IOException {
                    if (value == null || value.isEmpty()) out.nullValue(); else out.value(value.getAsInt());
                }
                @Override public OptionalInt read(JsonReader in) throws IOException {
                    if (in.peek() == JsonToken.NULL) { in.nextNull(); return OptionalInt.empty(); }
                    return OptionalInt.of(in.nextInt());
                }
            })
            .registerTypeAdapter(OptionalLong.class, new TypeAdapter<OptionalLong>() {
                @Override public void write(JsonWriter out, OptionalLong value) throws IOException {
                    if (value == null || value.isEmpty()) out.nullValue(); else out.value(value.getAsLong());
                }
                @Override public OptionalLong read(JsonReader in) throws IOException {
                    if (in.peek() == JsonToken.NULL) { in.nextNull(); return OptionalLong.empty(); }
                    return OptionalLong.of(in.nextLong());
                }
            })
            .registerTypeAdapter(OptionalDouble.class, new TypeAdapter<OptionalDouble>() {
                @Override public void write(JsonWriter out, OptionalDouble value) throws IOException {
                    if (value == null || value.isEmpty()) out.nullValue(); else out.value(value.getAsDouble());
                }
                @Override public OptionalDouble read(JsonReader in) throws IOException {
                    if (in.peek() == JsonToken.NULL) { in.nextNull(); return OptionalDouble.empty(); }
                    return OptionalDouble.of(in.nextDouble());
                }
            })
            .addSerializationExclusionStrategy(new DerivedCaches()).addDeserializationExclusionStrategy(new DerivedCaches()).create();
    /** This lazy, mutable memo is recomputed from the captured physical basis; it is not a decision input. */
    private static final class DerivedCaches implements ExclusionStrategy {
        @Override public boolean shouldSkipField(FieldAttributes field) {
            return field.getDeclaringClass() == ProductionChainAllocation.class && field.getName().equals("possibleMaterials");
        }
        @Override public boolean shouldSkipClass(Class<?> type) { return false; }
    }
    private static final class Optionals implements TypeAdapterFactory {
        @Override public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (type.getRawType() != Optional.class) return null;
            // Native context is Map<String,Object>: its Optional values have a raw runtime type.
            var argument = type.getType() instanceof ParameterizedType parameterized
                    ? parameterized.getActualTypeArguments()[0] : Object.class;
            @SuppressWarnings("unchecked") var delegate = (TypeAdapter<Object>)gson.getAdapter(TypeToken.get(argument));
            var adapter = new TypeAdapter<Optional<?>>() {
                @Override public void write(JsonWriter out, Optional<?> value) throws IOException {
                    if (value == null || value.isEmpty()) out.nullValue();
                    else {
                        Object actual = value.orElseThrow();
                        // Optional<interface> must retain the concrete immutable event, not serialize as {}.
                        gson.toJson(actual, actual.getClass(), out);
                    }
                }
                @Override public Optional<?> read(JsonReader in) throws IOException {
                    if (in.peek() == JsonToken.NULL) { in.nextNull(); return Optional.empty(); }
                    return Optional.ofNullable(delegate.read(in));
                }
            };
            @SuppressWarnings("unchecked") var typed = (TypeAdapter<T>)adapter;
            return typed;
        }
    }
    public record Input(String kind, int workLimit, Object query) { }
    private static final class Bounded extends FilterOutputStream {
        private final long limit;
        private long written;
        Bounded(OutputStream output, long limit) { super(output); this.limit = limit; }
        @Override public void write(int b) throws IOException { check(1); out.write(b); }
        @Override public void write(byte[] b, int off, int count) throws IOException { check(count); out.write(b, off, count); }
        private void check(int count) throws IOException {
            if (count > limit - written) throw new IOException("CHOICE_EVIDENCE_BYTE_LIMIT");
            written += count;
        }
    }
    public static void write(Path target, long maxBytes, Object value) throws IOException {
        if (maxBytes < 1 || maxBytes > MAX_BYTES || Files.exists(target)) throw new IOException("invalid evidence destination/bound");
        var partial = Path.of(target + ".partial");
        try (var out = new OutputStreamWriter(new Bounded(Files.newOutputStream(partial, StandardOpenOption.CREATE_NEW), maxBytes), StandardCharsets.UTF_8)) {
            JSON.toJson(value, out);
        }
        Files.move(partial, target);
    }
    public static Input read(Path source) throws IOException {
        if (Files.size(source) > MAX_BYTES) throw new IOException("choice evidence exceeds32MiB");
        try (var reader = new JsonReader(Files.newBufferedReader(source))) {
            String kind = null; int limit = -1; Object query = null;
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "kind" -> kind = reader.nextString();
                    case "workLimit" -> limit = reader.nextInt();
                    case "query" -> {
                        if (kind == null) throw new IOException("query kind must precede payload");
                        query = JSON.fromJson(reader, ProductionPlanningEvidence.queryType(kind));
                    }
                    default -> throw new IOException("unknown version-local input field");
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || query == null || limit < 0 || limit > 12000)
                throw new IOException("incomplete production input");
            return new Input(kind, limit, query);
        }
    }
    // Offline comparison only: Java sets have no iteration-order contract, including across JVMs.
    // The native streaming writer above preserves the original evidence bytes.
    private static final Gson COMPARISON = JSON.newBuilder().registerTypeAdapterFactory(new SetComparison()).create();
    private static final class SetComparison implements TypeAdapterFactory {
        @Override public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (!Set.class.isAssignableFrom(type.getRawType())) return null;
            var reader = gson.getDelegateAdapter(this, type);
            return new TypeAdapter<>() {
                @Override public void write(JsonWriter out, T value) throws IOException {
                    if (value == null) { out.nullValue(); return; }
                    var members = new ArrayList<JsonElement>();
                    for (Object member : (Set<?>) value) members.add(gson.toJsonTree(member));
                    members.sort(Comparator.comparing(JsonElement::toString));
                    out.beginArray();
                    for (var member : members) gson.toJson(member, out);
                    out.endArray();
                }
                @Override public T read(JsonReader in) throws IOException { return reader.read(in); }
            };
        }
    }
    /** Normalize only generated invocation UUIDs; retained input identities stay significant. Offline only. */
    public static JsonElement semantic(Object value) { return semantic(value, Set.of()); }
    public static JsonElement semantic(Object value, Set<String> retained) {
        var tree = COMPARISON.toJsonTree(value); stripInvocation(tree, retained); return tree;
    }
    private static void stripInvocation(JsonElement element, Set<String> retained) {
        if (element.isJsonObject()) {
            var object = element.getAsJsonObject();
            for (String field : List.of("query", "invocation")) {
                var value = object.get(field);
                if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    String text = value.getAsString();
                    if (!retained.contains(text) && text.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                        object.addProperty(field, "<fresh-invocation>");
                }
            }
            object.entrySet().forEach(entry -> stripInvocation(entry.getValue(), retained));
        } else if (element.isJsonArray()) element.getAsJsonArray().forEach(value -> stripInvocation(value, retained));
    }
}
