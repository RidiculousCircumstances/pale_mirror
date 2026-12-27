package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import java.io.*;
import java.util.*;

/** Closed local household schema, reusing the existing meal, grant and custody encodings. */
public final class SettlementActivityCodec {
    private static final int FORMAT = 15, MAX_BYTES = 4 * 1024 * 1024;
    private SettlementActivityCodec() { }
    public static byte[] event(SettlementActivityState.Changed event) {
        return write(out -> { out.writeByte(FORMAT); out.writeLong(event.expectedRevision()); out.writeUTF(event.resident().value()); person(out, event.person()); stock(out, event.stock()); });
    }
    public static SettlementActivityState.Changed event(byte[] bytes) {
        return read(bytes, in -> { int format = format(in); return new SettlementActivityState.Changed(in.readLong(), new SubjectId(in.readUTF()), person(in, format), stock(in)); });
    }
    public static byte[] snapshot(SettlementActivityState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeInt(state.people().size());
            for (var entry : new TreeMap<>(state.people()).entrySet()) { out.writeUTF(entry.getKey().value()); person(out, entry.getValue()); }
            stock(out, state.stock());
        });
    }
    public static SettlementActivityState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            int format = format(in); var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(); int count = in.readInt();
            if (count < 1 || count > SimulationCapacity.MAX_RESIDENTS) throw new IOException("invalid household size");
            var people = new LinkedHashMap<SubjectId, SettlementActivityState.Person>();
            for (int index = 0; index < count; index++) if (people.putIfAbsent(new SubjectId(in.readUTF()), person(in, format)) != null) throw new IOException("duplicate household member");
            return new SettlementActivityState(owner, revision, people, stock(in));
        });
    }
    private static void person(DataOutputStream out, SettlementActivityState.Person person) throws IOException {
        var nutrition = person.nutrition(); out.writeUTF(nutrition.status().name()); out.writeInt(nutrition.satietyUnits()); out.writeLong(nutrition.lastEvaluatedTick()); out.writeLong(nutrition.fractionalProgress());
        var starvation = person.starvation(); out.writeInt(starvation.severityUnits()); out.writeLong(starvation.exposureRemainder()); out.writeLong(starvation.recoveryRemainder());
        out.writeLong(person.mealsConsumed()); out.writeBoolean(person.meal().isPresent());
        if (person.meal().isPresent()) {
            var meal = person.meal().orElseThrow(); ResidentAuthorityCodec.change(out, meal.admission()); HumanPopulationStateCodec.writeMeal(out, meal.activity());
            out.writeBoolean(meal.storageSupply().isPresent());
            if (meal.storageSupply().isPresent()) ActorSupplyVisitCodec.write(out, new ActorSupplyVisit(meal.activity().executionId(), meal.activity().settlementId(), meal.supply(), Optional.empty()));
            out.writeUTF(meal.stage().name()); out.writeLong(meal.phaseAt()); surface(out, meal.dining()); surface(out, meal.returnTo()); out.writeBoolean(meal.release().isPresent());
            if (meal.release().isPresent()) ResidentAuthorityCodec.change(out, meal.release().orElseThrow());
            out.writeLong(meal.routeRevision()); out.writeBoolean(meal.seat().isPresent());
            if (meal.seat().isPresent()) SeatStateCodec.use(out, meal.seat().orElseThrow());
        }
        out.writeBoolean(person.production().isPresent()); if (person.production().isPresent()) HouseholdProductionCodec.write(out, person.production().orElseThrow());
        out.writeBoolean(person.fatigue().isPresent());
        if (person.fatigue().isPresent()) {
            var fatigue = person.fatigue().orElseThrow(); out.writeInt(fatigue.restUnits()); out.writeLong(fatigue.evaluatedTick()); out.writeLong(fatigue.remainder()); out.writeByte(fatigue.mode().wireTag());
        }
        if (person.recreation().isPresent()) {
            var recreation = person.recreation().orElseThrow(); out.writeInt(recreation.units()); out.writeLong(recreation.evaluatedTick()); out.writeLong(recreation.remainder()); out.writeByte(recreation.mode().wireTag());
        }
        out.writeBoolean(person.rest().isPresent());
        if (person.rest().isPresent()) {
            var sleep = person.rest().orElseThrow(); ResidentAuthorityCodec.change(out, sleep.admission()); out.writeBoolean(sleep.seat().isPresent());
            if (sleep.seat().isPresent()) SeatStateCodec.use(out, sleep.seat().orElseThrow());
            out.writeUTF(sleep.stage().name()); out.writeLong(sleep.phaseAt()); out.writeBoolean(sleep.settled()); surface(out, sleep.place()); out.writeLong(sleep.routeRevision());
            out.writeBoolean(sleep.release().isPresent()); if (sleep.release().isPresent()) ResidentAuthorityCodec.change(out, sleep.release().orElseThrow());
        }
    }
    private static SettlementActivityState.Person person(DataInputStream in, int format) throws IOException {
        var nutrition = new ResidentNutrition(ResidentNutritionStatus.valueOf(in.readUTF()), in.readInt(), in.readLong(), in.readLong());
        var starvation = new ResidentStarvation(in.readInt(), in.readLong(), in.readLong()); long consumed = in.readLong();
        Optional<SettlementActivityState.Meal> meal = Optional.empty();
        if (in.readBoolean()) {
            var admission = ResidentAuthorityCodec.change(in); if (!(admission instanceof ResidentAuthorityChange.Acquire acquire)) throw new IOException("meal lost its admission");
            var activity = HumanPopulationStateCodec.readMeal(in); Optional<ActorContainerItemOrder> supply = Optional.empty();
            if (in.readBoolean()) {
                var visit = ActorSupplyVisitCodec.read(in);
                if (!visit.execution().equals(activity.executionId()) || !visit.economicOwner().equals(activity.settlementId()) || !(visit.order() instanceof ActorContainerItemOrder order)) throw new IOException("meal lost its declared supply");
                supply = Optional.of(order);
            }
            var stage = SettlementActivityState.Stage.valueOf(in.readUTF()); long tick = in.readLong(); var dining = surface(in); var returnTo = surface(in);
            Optional<ResidentAuthorityChange.Release> release = Optional.empty();
            if (in.readBoolean()) { var request = ResidentAuthorityCodec.change(in); if (!(request instanceof ResidentAuthorityChange.Release value)) throw new IOException("meal lost its release"); release = Optional.of(value); }
            long routeRevision = in.readLong(); var seat = in.readBoolean() ? Optional.of(SeatStateCodec.use(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse>empty();
            meal = Optional.of(new SettlementActivityState.Meal(acquire, activity, supply, stage, tick, dining, returnTo, release, seat, routeRevision));
        }
        var production = in.readBoolean() ? Optional.of(HouseholdProductionCodec.read(in, format >= 14)) : Optional.<HouseholdProductionJob>empty();
        // Households saved before people rested know neither fatigue nor leisure.
        if (format < 15) return new SettlementActivityState.Person(nutrition, starvation, meal, consumed, production);
        var fatigue = in.readBoolean() ? Optional.of(new ResidentFatigue(in.readInt(), in.readLong(), in.readLong(), ResidentFatigue.Mode.fromWireTag(in.readUnsignedByte())))
                : Optional.<ResidentFatigue>empty();
        var recreation = fatigue.isPresent() ? Optional.of(new ResidentRecreation(in.readInt(), in.readLong(), in.readLong(), ResidentRecreation.Mode.fromWireTag(in.readUnsignedByte())))
                : Optional.<ResidentRecreation>empty();
        return new SettlementActivityState.Person(nutrition, starvation, meal, consumed, production, fatigue, recreation, in.readBoolean() ? Optional.of(sleep(in)) : Optional.empty());
    }
    private static HouseholdRest sleep(DataInputStream in) throws IOException {
        if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire admission)) throw new IOException("sleep lost its admission");
        var bed = in.readBoolean() ? Optional.of(SeatStateCodec.use(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse>empty();
        var stage = SettlementActivityState.Stage.valueOf(in.readUTF()); long phaseAt = in.readLong(); boolean asleep = in.readBoolean(); var place = surface(in); long route = in.readLong();
        Optional<ResidentAuthorityChange.Release> release = Optional.empty();
        if (in.readBoolean()) { if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Release value)) throw new IOException("sleep lost its release"); release = Optional.of(value); }
        return new HouseholdRest(admission, bed, stage, phaseAt, asleep, place, route, release);
    }
    private static void stock(DataOutputStream out, Optional<SettlementActivityState.StockUse> value) throws IOException {
        out.writeBoolean(value.isPresent()); if (value.isPresent()) { out.writeUTF(value.orElseThrow().resident().value()); ResourceStockCodec.change(out, value.orElseThrow().request()); }
    }
    private static Optional<SettlementActivityState.StockUse> stock(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return Optional.empty();
        return Optional.of(new SettlementActivityState.StockUse(new SubjectId(in.readUTF()), ResourceStockCodec.change(in, 0)));
    }
    private static void surface(DataOutputStream out, SurfaceAnchor value) throws IOException { out.writeInt(value.x()); out.writeInt(value.y()); out.writeInt(value.z()); }
    private static SurfaceAnchor surface(DataInputStream in) throws IOException { return new SurfaceAnchor(new BlockPosition(in.readInt(), in.readInt(), in.readInt())); }
    private static int format(DataInputStream in) throws IOException {
        int format = in.readUnsignedByte();
        if (format < 13 || format > FORMAT) throw new IOException("unsupported household schema");
        return format;
    }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); } if (bytes.size() > MAX_BYTES) throw new IOException("household payload too large"); return bytes.toByteArray(); }
        catch (IOException error) { throw new UncheckedIOException(error); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("household payload too large");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) { var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing household bytes"); return value; }
        catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
