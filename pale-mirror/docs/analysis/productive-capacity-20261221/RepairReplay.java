import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
public final class RepairReplay {
    private static <T> T project(String name, Function<byte[], T> initial, BiFunction<T, byte[], T> apply, Predicate<T> selected) throws Exception {
        String prefix = (Boolean.getBoolean("current") ? "replay-10/" : name.equals("production-station") ? "../bread-chain-20261221/" : "before-stock-72000/") + name;
        String key = null;
        T state = null;
        long seq = 0;
        for (var row : Files.readAllLines(Path.of(prefix + "-snapshots.tsv"))) {
            var parts = row.split("\t");
            var candidate = initial.apply(HexFormat.of().parseHex(parts[3]));
            if (selected.test(candidate)) {
                key = parts[0];
                state = candidate;
                seq = Long.parseLong(parts[1]);
                break;
            }
        }
        try (var rows = Files.newBufferedReader(Path.of(prefix + "-events.tsv"))) {
            for (String row; (row = rows.readLine()) != null;) {
                if (!row.startsWith(key + "\t")) continue;
                var parts = row.split("\t");
                if (Long.parseLong(parts[1]) != ++seq) throw new IllegalStateException("missing update");
                state = apply.apply(state, HexFormat.of().parseHex(parts[3]));
            }
        }
        System.out.println(name + " seq=" + seq);
        return Objects.requireNonNull(state);
    }
    public static void main(String[] args) throws Exception {
        var station = RepairReplay.<ProductionStationOwnerState>project("production-station", ProductionStationOwnerCodec::snapshot,
                (v, e) -> ProductionStationOwnerCodec.event(e).apply(v), v -> v.station().id().value().equals("station:structure-10-forge"));
        var stock = RepairReplay.<ResourceStockState>project("fungible-stock", ResourceStockCodec::snapshot,
                (v, e) -> v.apply(ResourceStockCodec.event(e)), v -> v.owner().subject().equals(station.home()));
        int inspected = 0, accepted = 0;
        for (var path : args) for (var row : Files.readAllLines(Path.of(path))) {
            var event = SettlementActivityCodec.event(HexFormat.of().parseHex(row.split("\t")[3]));
            var job = event.person().production().orElse(null);
            if (job == null || !job.station().equals(station.station()) || job.stage() != SettlementActivityState.Stage.ACTIVE
                    || job.maintenance().filter(m -> m.delivered() && m.transport().reservation().isEmpty()).isEmpty()) continue;
            if (inspected++ == 0) System.out.println("operation=" + job.operation().id() + " target=" + job.outputId()
                    + " recipe=" + job.operation().recipeId() + " intent=" + job.operation().intent());
            if (inspected == 1) {
                System.out.println("station=" + station.supply() + " operating=" + station.machine().operation().isPresent() + " pending=" + station.pending().isPresent());
                System.out.println("input=" + job.operation().inputCustody() + " stockBound=" + ProductionStationReview.boundInputs(station, stock, job.operation())
                        + " step=" + stock.allocations().plan().flatMap(plan -> plan.step(station.owner()))
                        + " accepted=" + station.supply().map(stock.allocations()::acceptsPreparation));
            }
            if (ProductionMaintenanceReview.prepared(station, stock, job.operation())) accepted++;
        }
        System.out.println("observed bindings=" + inspected + " match=" + accepted);
        if (inspected == 0 || (Boolean.getBoolean("current") ? accepted != 0 : inspected != accepted)) throw new IllegalStateException("review order and live inputs");
    }
}
