package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.*;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.*;

/** The whole object graph of a paused run: owners, journals and the deliveries still in the queue.
 * It is diagnostic host storage for the same build of this simulator, never a game save.
 * Everything unknown is refused by name, so a restored run cannot silently differ. Sealed genesis facts are
 * references into the foundation package. Fields marked volatile or transient are recomputed reading caches. */
final class SavedState {
    private static final int FORMAT = 1;
    private static final String OURS = "io.farfrontier.palemirror.";
    private static final byte NULL = 0, BACK = 1, GENESIS = 2, CONSTANT = 3, STRING = 4, BOX = 5, ENUM = 6, RECORD = 7, OBJECT = 8,
            LAMBDA = 9, LIST = 10, SET = 11, MAP = 12, HASH_MAP = 13, TREE_MAP = 14, TREE_SET = 15, ARRAY_LIST = 16, DEQUE = 17,
            OPTIONAL = 18, ARRAY = 19, CLASS = 20, TEXT = 21, HOST = 22, HASH_SET = 23, QUEUE = 24, UUID_VALUE = 25, ENTRY = 26,
            ENUM_MAP = 27, OPTIONAL_LONG = 28, OPTIONAL_INT = 29, LINKED_MAP = 30, LINKED_SET = 31, FIXED_LIST = 32, TOKEN = 33, WORLD = 34, WEAK = 35;

    /** Host services without state of their own, created again by the reading process. */
    interface Host { Object create(); }

    private SavedState() { }

    /** Immutable genesis objects by the path of components that leads to them. */
    private static Map<Object, String> genesis(Object root) {
        var paths = new IdentityHashMap<Object, String>();
        var pending = new ArrayDeque<Object>();
        paths.put(root, "genesis");
        pending.add(root);
        while (!pending.isEmpty()) {
            var value = pending.remove();
            var path = paths.get(value);
            if (value instanceof List<?> list) {
                int index = 0;
                for (var item : list) reach(paths, pending, item, path + "/" + index++);
            } else if (value instanceof Map<?, ?> map) {
                for (var entry : map.entrySet()) if (entry.getKey() instanceof Record || entry.getKey() instanceof String)
                    reach(paths, pending, entry.getValue(), path + "/{" + entry.getKey() + "}");
            } else if (value instanceof Set<?>) continue;
            else if (value instanceof Optional<?> option) option.ifPresent(item -> reach(paths, pending, item, path + "/value"));
            else if (value.getClass().getName().startsWith(OURS)) for (var field : fields(value.getClass()))
                if (!field.getType().isPrimitive()) reach(paths, pending, get(field, value), path + "/" + field.getName());
        }
        return paths;
    }

    private static void reach(Map<Object, String> paths, Deque<Object> pending, Object value, String path) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>
                || value.getClass().isHidden() || !value.getClass().getName().startsWith(OURS) && !(value instanceof List<?>)
                && !(value instanceof Optional<?>) && !(value instanceof Map<?, ?>) && !(value instanceof Set<?>)) return;
        if (!value.getClass().getName().startsWith(OURS) && (value instanceof Collection<?> all && all.isEmpty() || value instanceof Map<?, ?> map && map.isEmpty()
                || value instanceof Optional<?> option && option.isEmpty())) return;
        if (paths.putIfAbsent(value, path) == null) pending.add(value);
    }

    private static final Map<Class<?>, List<Field>> FIELDS = new HashMap<>();
    private static List<Field> fields(Class<?> type) {
        return FIELDS.computeIfAbsent(type, ignored -> {
            var result = new ArrayList<Field>();
            for (Class<?> at = type; at != Object.class; at = at.getSuperclass()) {
                // The abstract JDK collections keep only recomputed views.
                if (at == AbstractMap.class || at == AbstractList.class || at == AbstractSet.class || at == AbstractCollection.class) continue;
                if (!at.getName().startsWith(OURS) && !at.getName().startsWith("java.util.Collections$") && at != Record.class)
                    throw new UnsupportedOperationException("no saved form for the parent " + at.getName() + " of " + type.getName());
                for (var field : at.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || Modifier.isVolatile(field.getModifiers())
                            || Modifier.isTransient(field.getModifiers())) continue;
                    field.setAccessible(true);
                    result.add(field);
                }
            }
            return List.copyOf(result);
        });
    }

    private static Object get(Field field, Object from) {
        try { return field.get(from); }
        catch (IllegalAccessException denied) { throw new IllegalStateException(denied); }
    }

    private static Object jdk(Class<?> type, String field, Object from) {
        try {
            var access = type.getDeclaredField(field);
            access.setAccessible(true);
            return access.get(from);
        } catch (ReflectiveOperationException missing) { throw new IllegalStateException(missing); }
    }

    private static int capacity(Object map) {
        var table = jdk(HashMap.class, "table", map);
        return table == null ? 0 : Array.getLength(table);
    }

    private static String fingerprint(Class<?> type) throws IOException {
        var name = type.getName();
        try (var code = type.getResourceAsStream(name.substring(name.lastIndexOf('.') + 1) + ".class")) {
            return ScenarioRun.sha(Objects.requireNonNull(code, name).readAllBytes());
        }
    }

    static void write(OutputStream target, String world, Object genesis, Object root) throws IOException {
        try (var out = new DataOutputStream(new BufferedOutputStream(new java.util.zip.GZIPOutputStream(target, 1 << 16), 1 << 16))) {
            out.writeInt(FORMAT);
            out.writeUTF(world);
            deeply(() -> { new Writer(out, genesis(genesis)).put(root); return null; });
        }
    }

    static Object read(InputStream source, String world, Object genesis, Map<Class<?>, Host> hosts) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(new java.util.zip.GZIPInputStream(source, 1 << 16), 1 << 16))) {
            if (in.readInt() != FORMAT) throw new IOException("saved state has another format");
            if (!in.readUTF().equals(world)) throw new IOException("saved state belongs to another foundation");
            var paths = new HashMap<String, Object>();
            genesis(genesis).forEach((value, path) -> paths.put(path, value));
            var result = deeply(() -> { var reader = new Reader(in, paths, hosts); return reader.verified(reader.get("root")); });
            if (in.read() != -1) throw new IOException("saved state has a tail");
            return result;
        }
    }

    /** Object graphs nest deeper than an ordinary thread stack. */
    private static Object deeply(java.util.concurrent.Callable<Object> work) throws IOException {
        var task = new java.util.concurrent.FutureTask<>(work);
        var thread = new Thread(null, task, "saved-state", 1L << 30);
        thread.start();
        try { return task.get(); }
        catch (InterruptedException stopped) { throw new IOException(stopped); }
        catch (java.util.concurrent.ExecutionException failed) {
            if (failed.getCause() instanceof IOException io) throw io;
            throw new IllegalStateException(failed.getCause().getMessage(), failed.getCause());
        }
    }

    private static final class Writer {
        private final DataOutputStream out;
        private final Map<Object, String> genesis;
        private final Map<Object, Integer> seen = new IdentityHashMap<>();
        private final Map<String, Integer> names = new HashMap<>();
        private final Map<Object, String> constants = new IdentityHashMap<>();
        private final Set<Class<?>> scanned = new HashSet<>();
        private final Set<Class<?>> described = new HashSet<>();
        private final ArrayDeque<String> path = new ArrayDeque<>();

        Writer(DataOutputStream out, Map<Object, String> genesis) {
            this.out = out;
            this.genesis = genesis;
        }

        private void name(String value) throws IOException {
            var known = names.putIfAbsent(value, names.size());
            if (known != null) { out.writeInt(known); return; }
            out.writeInt(-1);
            var bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            out.writeInt(bytes.length);
            out.write(bytes);
        }

        /** Shared sentinel values are compared by identity in owner code. */
        private void scan(Class<?> type) {
            var host = type.getNestHost();
            for (var at : host == type ? List.of(type) : List.of(type, host)) {
                if (!at.getName().startsWith(OURS) || !scanned.add(at)) continue;
                for (var field : at.getDeclaredFields()) {
                    int kind = field.getModifiers();
                    if (!Modifier.isStatic(kind) || !Modifier.isFinal(kind) || field.getType().isPrimitive()) continue;
                    field.setAccessible(true);
                    var value = SavedState.get(field, null);
                    if (value == null || value instanceof Enum<?>) continue;
                    if (value.getClass().getName().startsWith(OURS) || value instanceof Comparator<?>)
                        constants.putIfAbsent(value, at.getName() + "#" + field.getName());
                }
            }
        }

        private Class<?> host(Class<?> lambda) {
            var name = lambda.getName();
            int end = name.indexOf("$$Lambda");
            try { return end < 0 ? lambda : Class.forName(name.substring(0, end), true, SavedState.class.getClassLoader()); }
            catch (ClassNotFoundException unknown) { return lambda; }
        }

        private void put(String step, Object value) throws IOException {
            path.addLast(step);
            put(value);
            path.removeLast();
        }

        private void all(int size, Iterable<?> values) throws IOException {
            out.writeInt(size);
            int index = 0;
            for (var value : values) put("[" + index++ + "]", value);
        }

        private void entries(Map<?, ?> values) throws IOException {
            out.writeInt(values.size());
            for (var entry : values.entrySet()) {
                put("key", entry.getKey());
                put("{" + (entry.getKey() instanceof Record || entry.getKey() instanceof String ? entry.getKey() : "?") + "}", entry.getValue());
            }
        }

        void put(Object value) throws IOException {
            if (value == null) { out.writeByte(NULL); return; }
            if (value instanceof String text) { out.writeByte(STRING); name(text); return; }
            if (value instanceof Number || value instanceof Boolean || value instanceof Character) { box(value); return; }
            if (value instanceof Enum<?> item) {
                out.writeByte(ENUM);
                name(item.getDeclaringClass().getName());
                name(item.name());
                return;
            }
            var known = seen.get(value);
            if (known != null) { out.writeByte(BACK); out.writeInt(known); return; }
            var origin = genesis.get(value);
            if (origin != null) { out.writeByte(GENESIS); name(origin); return; }
            if (value instanceof FrontierWorldState world) { geography(world); return; }
            var type = value.getClass();
            scan(host(type));
            var constant = constants.get(value);
            if (constant != null) { out.writeByte(CONSTANT); name(constant); return; }
            seen.put(value, seen.size());
            try { body(value, type); }
            catch (UnsupportedOperationException refused) {
                if (refused.getMessage().contains(" at ")) throw refused;
                throw new UnsupportedOperationException(refused.getMessage() + " at " + String.join(".", path), refused);
            }
        }

        /** A geography is the sealed world and the owner images published into it since. */
        private void geography(FrontierWorldState world) throws IOException {
            seen.put(world, seen.size());
            out.writeByte(WORLD);
            put("siteUses", world.siteUses());
            put("forest", world.forest());
            put("extractionSites", world.extractionSites());
            put("resourceSites", world.resourceSites());
            put("navigationGeometry", world.navigationGeometry());
        }

        private void box(Object value) throws IOException {
            out.writeByte(BOX);
            switch (value) {
                case Long number -> { out.writeByte('J'); out.writeLong(number); }
                case Integer number -> { out.writeByte('I'); out.writeInt(number); }
                case Boolean flag -> { out.writeByte('Z'); out.writeBoolean(flag); }
                case Double number -> { out.writeByte('D'); out.writeDouble(number); }
                case Float number -> { out.writeByte('F'); out.writeFloat(number); }
                case Byte number -> { out.writeByte('B'); out.writeByte(number); }
                case Short number -> { out.writeByte('S'); out.writeShort(number); }
                case Character letter -> { out.writeByte('C'); out.writeChar(letter); }
                default -> throw new UnsupportedOperationException("no saved form for number " + value.getClass().getName());
            }
        }

        private void body(Object value, Class<?> type) throws IOException {
            var name = type.getName();
            if (type.isHidden()) { lambda(value, type); return; }
            if (value instanceof io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules) {
                out.writeByte(HOST);
                name(name);
            } else if (type.isArray()) {
                out.writeByte(ARRAY);
                name(type.getComponentType().getName());
                int length = Array.getLength(value);
                out.writeInt(length);
                for (int i = 0; i < length; i++) put("[" + i + "]", Array.get(value, i));
            } else if (type.isRecord() && name.startsWith(OURS)) {
                out.writeByte(RECORD);
                shape(type);
                for (var field : fields(type)) put(field.getName(), SavedState.get(field, value));
            } else if (name.startsWith(OURS) || name.startsWith("java.util.Collections$Unmodifiable")) {
                out.writeByte(OBJECT);
                shape(type);
                for (var field : fields(type)) put(field.getName(), SavedState.get(field, value));
            } else jdk(value, type, name);
        }

        /** A changed class is refused by its field list on reading. */
        private void shape(Class<?> type) throws IOException {
            name(type.getName());
            if (!described.add(type)) return;
            var names = fields(type).stream().map(field -> field.getName() + ":" + field.getType().getName()).toList();
            name(String.join(",", names));
        }

        private void jdk(Object value, Class<?> type, String name) throws IOException {
            if (type == ArrayList.class) { out.writeByte(ARRAY_LIST); all(((List<?>) value).size(), (List<?>) value); }
            else if (type == LinkedHashMap.class) { out.writeByte(LINKED_MAP); entries((Map<?, ?>) value); }
            else if (type == HashMap.class) { out.writeByte(HASH_MAP); out.writeInt(capacity(value)); entries((Map<?, ?>) value); }
            else if (type == LinkedHashSet.class) { out.writeByte(LINKED_SET); all(((Set<?>) value).size(), (Set<?>) value); }
            else if (type == HashSet.class) {
                out.writeByte(HASH_SET);
                out.writeInt(capacity(SavedState.jdk(HashSet.class, "map", value)));
                all(((Set<?>) value).size(), (Set<?>) value);
            } else if (type == TreeMap.class) {
                out.writeByte(TREE_MAP);
                put("order", ((TreeMap<?, ?>) value).comparator());
                entries((Map<?, ?>) value);
            } else if (type == TreeSet.class) {
                out.writeByte(TREE_SET);
                put("order", ((TreeSet<?>) value).comparator());
                all(((Set<?>) value).size(), (Set<?>) value);
            } else if (type == PriorityQueue.class) {
                out.writeByte(QUEUE);
                put("order", ((PriorityQueue<?>) value).comparator());
                all(((Collection<?>) value).size(), (Collection<?>) value);
            } else if (type == ArrayDeque.class) { out.writeByte(DEQUE); all(((Collection<?>) value).size(), (Collection<?>) value); }
            else if (type == EnumMap.class) {
                out.writeByte(ENUM_MAP);
                name(((Class<?>) SavedState.jdk(EnumMap.class, "keyType", value)).getName());
                entries((Map<?, ?>) value);
            } else if (type == Optional.class) { out.writeByte(OPTIONAL); put("value", ((Optional<?>) value).orElse(null)); }
            else if (type == OptionalLong.class) {
                out.writeByte(OPTIONAL_LONG);
                put("value", ((OptionalLong) value).isPresent() ? ((OptionalLong) value).getAsLong() : null);
            } else if (type == OptionalInt.class) {
                out.writeByte(OPTIONAL_INT);
                put("value", ((OptionalInt) value).isPresent() ? ((OptionalInt) value).getAsInt() : null);
            } else if (type == UUID.class) {
                out.writeByte(UUID_VALUE);
                out.writeLong(((UUID) value).getMostSignificantBits());
                out.writeLong(((UUID) value).getLeastSignificantBits());
            } else if (type == Object.class) out.writeByte(TOKEN);
            // The collector may drop such a hint at any time, so its reader already compares in full without it.
            else if (type == java.lang.ref.WeakReference.class) out.writeByte(WEAK);
            else if (type == StringBuilder.class) { out.writeByte(TEXT); name(value.toString()); }
            else if (type == Class.class) { out.writeByte(CLASS); name(((Class<?>) value).getName()); }
            else if (value instanceof Map.Entry<?, ?> entry && (name.equals("java.util.KeyValueHolder")
                    || type == AbstractMap.SimpleImmutableEntry.class)) {
                out.writeByte(ENTRY);
                put("key", entry.getKey());
                put("value", entry.getValue());
            } else if (name.equals("java.util.Arrays$ArrayList")) { out.writeByte(FIXED_LIST); all(((List<?>) value).size(), (List<?>) value); }
            else if (name.startsWith("java.util.ImmutableCollections$") || name.startsWith("java.util.Collections$Empty")
                    || name.startsWith("java.util.Collections$Singleton")) {
                switch (value) {
                    case List<?> list -> { out.writeByte(LIST); all(list.size(), list); }
                    case Set<?> set -> { out.writeByte(SET); all(set.size(), set); }
                    case Map<?, ?> map -> { out.writeByte(MAP); entries(map); }
                    default -> throw new UnsupportedOperationException("no saved form for " + name);
                }
            } else throw new UnsupportedOperationException("no saved form for " + name);
        }

        private void lambda(Object value, Class<?> type) throws IOException {
            SerializedLambda form;
            try {
                var replace = type.getDeclaredMethod("writeReplace");
                replace.setAccessible(true);
                form = (SerializedLambda) replace.invoke(value);
            } catch (ReflectiveOperationException plain) {
                throw new UnsupportedOperationException("callback is not serializable: " + type.getName(), plain);
            }
            out.writeByte(LAMBDA);
            var owner = form.getCapturingClass().replace('/', '.');
            name(owner);
            if (described.add(type(owner))) name(fingerprint(type(owner)));
            for (var part : List.of(form.getFunctionalInterfaceClass(), form.getFunctionalInterfaceMethodName(),
                    form.getFunctionalInterfaceMethodSignature(), form.getImplClass(), form.getImplMethodName(),
                    form.getImplMethodSignature(), form.getInstantiatedMethodType())) name(part);
            out.writeInt(form.getImplMethodKind());
            out.writeInt(form.getCapturedArgCount());
            for (int i = 0; i < form.getCapturedArgCount(); i++) put(owner + "::" + form.getImplMethodName() + "(" + i + ")", form.getCapturedArg(i));
        }
    }

    private static Class<?> type(String name) {
        return switch (name) {
            case "long" -> long.class;
            case "int" -> int.class;
            case "boolean" -> boolean.class;
            case "double" -> double.class;
            case "float" -> float.class;
            case "byte" -> byte.class;
            case "short" -> short.class;
            case "char" -> char.class;
            default -> {
                try { yield Class.forName(name, true, SavedState.class.getClassLoader()); }
                catch (ClassNotFoundException missing) { throw new IllegalArgumentException("saved state names a missing class " + name); }
            }
        };
    }

    private static final class Reader {
        private static final sun.reflect.ReflectionFactory FACTORY = sun.reflect.ReflectionFactory.getReflectionFactory();
        /** An immutable value that is still being read: only a field of an ordinary object can wait for it. */
        private record Unfinished(int id) { }
        private final DataInputStream in;
        private final Map<String, Object> genesis;
        private final Map<Class<?>, Host> hosts;
        private final List<Object> values = new ArrayList<>();
        private final List<String> names = new ArrayList<>();
        private final Map<Integer, List<java.util.function.Consumer<Object>>> waiting = new HashMap<>();
        private final List<Object> lookups = new ArrayList<>();
        private final Set<Class<?>> described = new HashSet<>();
        private final Map<Class<?>, Constructor<?>> constructors = new HashMap<>();

        Reader(DataInputStream in, Map<String, Object> genesis, Map<Class<?>, Host> hosts) {
            this.in = in;
            this.genesis = genesis;
            this.hosts = hosts;
        }

        private String name() throws IOException {
            int known = in.readInt();
            if (known >= 0) return names.get(known);
            var bytes = new byte[in.readInt()];
            in.readFully(bytes);
            var text = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            names.add(text);
            return text;
        }

        /** An own hash layout may depend on values that differ between processes; such a container is refused. */
        Object verified(Object root) {
            if (!waiting.isEmpty()) throw new IllegalStateException("saved state left unresolved references");
            for (var value : lookups) {
                var keys = value instanceof Map<?, ?> map ? map.keySet() : (Set<?>) value;
                for (var key : keys) if (!keys.contains(key))
                    throw new IllegalStateException("restored " + value.getClass().getName() + " cannot find its own key " + key);
            }
            return root;
        }

        private Object get(String where) throws IOException {
            var value = any();
            if (value instanceof Unfinished) throw new IllegalStateException("saved state has a cycle through an immutable value in " + where);
            return value;
        }

        private Class<?> shape() throws IOException {
            var type = type(name());
            if (described.add(type)) {
                var saved = name();
                var current = String.join(",", fields(type).stream().map(field -> field.getName() + ":" + field.getType().getName()).toList());
                if (!saved.equals(current)) throw new IllegalArgumentException("saved state has another shape of " + type.getName());
            }
            return type;
        }

        private Object any() throws IOException {
            byte tag = in.readByte();
            switch (tag) {
                case NULL: return null;
                case BACK: {
                    int id = in.readInt();
                    var value = values.get(id);
                    return value == null ? new Unfinished(id) : value;
                }
                case GENESIS: {
                    var path = name();
                    return Objects.requireNonNull(genesis.get(path), path);
                }
                case CONSTANT: {
                    var path = name();
                    int split = path.indexOf('#');
                    try {
                        var field = type(path.substring(0, split)).getDeclaredField(path.substring(split + 1));
                        field.setAccessible(true);
                        return field.get(null);
                    } catch (ReflectiveOperationException missing) { throw new IllegalArgumentException("saved constant is gone " + path); }
                }
                case STRING: return name();
                case BOX: return box();
                case ENUM: return constant(type(name()), name());
                default:
            }
            int id = values.size();
            values.add(null);
            var value = body(tag, id);
            if (values.get(id) == null) values.set(id, value);
            var late = waiting.remove(id);
            if (late != null) late.forEach(setter -> setter.accept(value));
            return value;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static Object constant(Class<?> type, String name) { return Enum.valueOf((Class) type, name); }

        private Object box() throws IOException {
            return switch (in.readByte()) {
                case 'J' -> in.readLong();
                case 'I' -> in.readInt();
                case 'Z' -> in.readBoolean();
                case 'D' -> in.readDouble();
                case 'F' -> in.readFloat();
                case 'B' -> in.readByte();
                case 'S' -> in.readShort();
                case 'C' -> (Object) in.readChar();
                default -> throw new IOException("damaged number");
            };
        }

        private <C extends Collection<Object>> C fill(C target) throws IOException {
            int size = in.readInt();
            for (int i = 0; i < size; i++) target.add(get(target.getClass().getName()));
            return target;
        }

        private <M extends Map<Object, Object>> M entries(M target) throws IOException {
            int size = in.readInt();
            for (int i = 0; i < size; i++) target.put(get("map key"), get("map value"));
            return target;
        }

        private <T> T early(int id, T value) {
            values.set(id, value);
            return value;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object body(byte tag, int id) throws IOException {
            return switch (tag) {
                case RECORD -> record();
                case OBJECT -> object(id);
                case LAMBDA -> lambda();
                case HOST -> Objects.requireNonNull(hosts.get(type(name())), "host service").create();
                case LIST -> {
                    var items = fill(new ArrayList<>());
                    yield items.contains(null) ? Collections.unmodifiableList(items) : List.copyOf(items);
                }
                case SET -> Set.copyOf(fill(new ArrayList<>()));
                case MAP -> Map.copyOf(entries(new LinkedHashMap<>()));
                case ARRAY_LIST -> fill(early(id, new ArrayList<>()));
                case FIXED_LIST -> Arrays.asList(fill(new ArrayList<>()).toArray());
                case LINKED_MAP -> entries(early(id, new LinkedHashMap<>()));
                case HASH_MAP -> {
                    int capacity = in.readInt();
                    yield entries(early(id, capacity == 0 ? new HashMap<>() : new HashMap<>(capacity)));
                }
                case LINKED_SET -> fill(early(id, new LinkedHashSet<>()));
                case HASH_SET -> {
                    int capacity = in.readInt();
                    yield fill(early(id, capacity == 0 ? new HashSet<>() : new HashSet<>(capacity)));
                }
                case TREE_MAP -> entries(early(id, new TreeMap<>((Comparator<Object>) get("order"))));
                case TREE_SET -> fill(early(id, new TreeSet<>((Comparator<Object>) get("order"))));
                case QUEUE -> fill(early(id, new PriorityQueue<>((Comparator<Object>) get("order"))));
                case DEQUE -> fill(early(id, new ArrayDeque<>()));
                case ENUM_MAP -> entries(early(id, (Map<Object, Object>) new EnumMap(type(name()))));
                case OPTIONAL -> Optional.ofNullable(get("optional"));
                case OPTIONAL_LONG -> get("optional") instanceof Long number ? OptionalLong.of(number) : OptionalLong.empty();
                case OPTIONAL_INT -> get("optional") instanceof Integer number ? OptionalInt.of(number) : OptionalInt.empty();
                case UUID_VALUE -> new UUID(in.readLong(), in.readLong());
                case TOKEN -> new Object();
                case WEAK -> new java.lang.ref.WeakReference<>(null);
                case WORLD -> ((FrontierWorldState) genesis.get("genesis/origin")).withChanges(FrontierWorldStateUpdate.begin()
                        .siteUses((io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState) get("land"))
                        .forest((io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState) get("forest"))
                        .extractionSites((io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState) get("mines"))
                        .resourceSites((ResourceSiteState) get("fields"))
                        .navigationGeometry((io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState) get("navigation")));
                case TEXT -> new StringBuilder(name());
                case CLASS -> type(name());
                case ENTRY -> Map.entry(get("entry"), get("entry"));
                case ARRAY -> {
                    var array = early(id, Array.newInstance(type(name()), in.readInt()));
                    for (int i = 0; i < Array.getLength(array); i++) Array.set(array, i, get("array"));
                    yield array;
                }
                default -> throw new IOException("damaged saved state");
            };
        }

        private Object record() throws IOException {
            var type = shape();
            var parts = fields(type);
            var arguments = new Object[parts.size()];
            for (int i = 0; i < arguments.length; i++) arguments[i] = get(type.getName() + "." + parts.get(i).getName());
            try {
                var constructor = constructors.computeIfAbsent(type, ignored -> {
                    try {
                        var found = type.getDeclaredConstructor(Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType).toArray(Class<?>[]::new));
                        found.setAccessible(true);
                        return found;
                    } catch (NoSuchMethodException missing) { throw new IllegalStateException(missing); }
                });
                return constructor.newInstance(arguments);
            } catch (InvocationTargetException refused) {
                throw new IllegalStateException("saved " + type.getName() + " refused: " + refused.getCause(), refused.getCause());
            } catch (ReflectiveOperationException broken) { throw new IllegalStateException(broken); }
        }

        private Object object(int id) throws IOException {
            var type = shape();
            Object value;
            try {
                value = constructors.computeIfAbsent(type, ignored -> {
                    try { return FACTORY.newConstructorForSerialization(type, Object.class.getDeclaredConstructor()); }
                    catch (NoSuchMethodException missing) { throw new IllegalStateException(missing); }
                }).newInstance();
            } catch (ReflectiveOperationException broken) { throw new IllegalStateException(broken); }
            values.set(id, value);
            for (var field : fields(type)) {
                var part = any();
                if (part instanceof Unfinished later)
                    waiting.computeIfAbsent(later.id(), ignored -> new ArrayList<>()).add(ready -> set(field, value, ready));
                else set(field, value, part);
            }
            if (value instanceof Map<?, ?> || value instanceof Set<?>) lookups.add(value);
            if (value instanceof ResourceFieldCycle.Soil soil) {
                // Catalog soils are compared by identity; only the five named ones are class constants.
                var declared = ResourceFieldCycle.Soil.valueOf(soil.name());
                values.set(id, declared);
                return declared;
            }
            return value;
        }

        private static void set(Field field, Object target, Object value) {
            try { field.set(target, value); }
            catch (IllegalAccessException denied) { throw new IllegalStateException(denied); }
        }

        private Object lambda() throws IOException {
            var owner = type(name());
            if (described.add(owner) && !name().equals(fingerprint(owner)))
                throw new IllegalArgumentException("saved deliveries belong to another build of " + owner.getName());
            var parts = new String[7];
            for (int i = 0; i < parts.length; i++) parts[i] = name();
            int kind = in.readInt();
            var captured = new Object[in.readInt()];
            for (int i = 0; i < captured.length; i++) captured[i] = get(owner.getName() + "::" + parts[4]);
            var form = new SerializedLambda(owner, parts[0], parts[1], parts[2], kind, parts[3], parts[4], parts[5], parts[6], captured);
            try {
                var restore = owner.getDeclaredMethod("$deserializeLambda$", SerializedLambda.class);
                restore.setAccessible(true);
                return restore.invoke(null, form);
            } catch (ReflectiveOperationException missing) { throw new IllegalStateException("saved delivery is gone " + parts[4], missing); }
        }
    }
}
