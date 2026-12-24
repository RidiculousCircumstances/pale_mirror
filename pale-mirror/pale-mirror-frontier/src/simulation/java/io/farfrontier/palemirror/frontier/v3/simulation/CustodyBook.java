package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Audits already decided COLD operations. Charges come from command witnesses;
 * measured balances come from the full custody image, including personal lots. */
final class CustodyBook {
    record Journal(long tick, long predecessor, long successor, String producerKind, String producer, String operation, long sequence,
            String flow, String item, String debitAccount, String creditAccount, long input, long output, long transferred, long opening, long closing) { }

    private static final class History {
        long extracted;
        long produced;
        long burned;
        long processed;
        long consumed;
        long moved;
    }

    private final Map<String, Long> opening;
    private final TreeMap<String, History> totals = new TreeMap<>();
    private final List<Journal> journal = new ArrayList<>();
    private ResourceStockState last;
    private long lastTick;

    CustodyBook(ResourceStockState state) {
        last = state;
        opening = read(state);
        opening.keySet().forEach(item -> totals.put(item, new History()));
    }

    private static Map<String, Long> read(ResourceStockState state) {
        var balances = new TreeMap<String, Long>();
        for (var part : state.resources().lots().values()) {
            if (!part.economicOwnerId().equals(state.owner().subject()))
                throw new UnsupportedOperationException("a nonlocal resource lot requires a network account");
            balances.merge(part.itemKind(), (long) part.quantity(), Math::addExact);
        }
        return balances;
    }

    private static void charge(ResourceStockState state, Map<SubjectId, Integer> lots,
            Map<String, Long> result) {
        lots.forEach((key, units) -> {
            var reference = state.resources().lots().get(key);
            if (reference == null || units < 1 || units > reference.quantity())
                throw new IllegalArgumentException("charge outside captured lot");
            result.merge(reference.itemKind(), units.longValue(), Math::addExact);
        });
    }

    private static long held(ResourceStockState state, SubjectId id, String kind) {
        var location = state.resources().accounts().get(id);
        if (location == null) return 0;
        return location.lotQuantities().entrySet().stream()
                .filter(part -> state.resources().lots().get(part.getKey()).itemKind().equals(kind))
                .mapToLong(Map.Entry::getValue).sum();
    }

    ResourceStockState apply(ResourceStockState prior, ResourceStockChange event, long now) {
        if (!prior.owner().equals(last.owner()) || prior.revision() < last.revision()
                || !prior.resources().equals(last.resources()) || now < lastTick)
            throw new IllegalStateException("missing receipt before stock change at " + now);
        var next = prior.apply(event);
        if (prior.accepted(event)) {
            if (!next.equals(prior)) throw new IllegalStateException("a retried receipt affected stock twice");
            return next;
        }
        if (!next.accepted(event)) throw new IllegalStateException("stock receipt was refused");
        var before = read(prior);
        var after = read(next);
        var incoming = new TreeMap<String, Long>();
        var spending = new TreeMap<String, Long>();
        var internal = new TreeMap<String, Long>();
        SubjectId source = null, destination = null;
        String channel = "control";
        if (event instanceof ResourceExtractionAccrued grant) {
            channel = "extraction";
            destination = grant.account();
            // part() can include the lot already carried. Only this work receipt's output is new material.
            incoming.put(grant.output().itemKind(), (long) grant.output().quantity());
        } else if (event instanceof ResourceStockColdChange.Consume debit) {
            channel = "meal";
            source = debit.expected().id();
            charge(prior, debit.lots(), spending);
        } else if (event instanceof StationStockCold station) {
            channel = station.use() instanceof StationStockUse.Fuel ? "heat" : "station";
            source = station.use().expected().id();
            charge(prior, station.use().lots(), spending);
            if (station.use() instanceof StationStockUse.Recipe production) {
                destination = production.outputAccount();
                incoming.put(production.output().itemKind(), (long) production.output().quantity());
            }
        } else if (event instanceof ResourceStockColdChange.Transfer haul
                && haul.order().portion() instanceof ActorContainerItemOrder.Portion.Fungible units) {
            channel = "internal";
            source = units.sourceAccountId();
            destination = units.destinationAccountId();
            charge(prior, units.lotQuantities(), internal);
        }
        var kinds = new TreeSet<>(before.keySet());
        kinds.addAll(after.keySet());
        kinds.addAll(incoming.keySet());
        kinds.addAll(spending.keySet());
        for (var name : kinds) {
            long start = before.getOrDefault(name, 0L);
            long finish = after.getOrDefault(name, 0L);
            long supply = incoming.getOrDefault(name, 0L);
            long expense = spending.getOrDefault(name, 0L);
            long moved = internal.getOrDefault(name, 0L);
            if (start + supply - expense != finish)
                throw new IllegalStateException("unbalanced " + name + " on " + event.operation() + " at " + now
                        + " measured " + start + " -> " + finish + " declared +" + supply + " -" + expense);
            if (supply == 0 && expense == 0 && moved == 0) continue;
            if (source != null
                    && held(prior, source, name) - held(next, source, name) != expense + moved)
                throw new IllegalStateException("unmatched debit in " + source + " at " + now + " for " + name);
            if (destination != null && held(next, destination, name) - held(prior, destination, name) != supply + moved)
                throw new IllegalStateException("unmatched arrival in " + destination + " at " + now + " for " + name);
            var account = totals.computeIfAbsent(name, ignored -> new History());
            switch (channel) {
                case "extraction" -> account.extracted += supply;
                case "meal" -> account.consumed += expense;
                case "heat" -> account.burned += expense;
                case "station" -> { account.produced += supply; account.processed += expense; }
                case "internal" -> account.moved += moved;
                default -> throw new IllegalStateException("unknown physical flow");
            }
            var id = event.operation();
            journal.add(new Journal(now, prior.revision(), next.revision(), id.producer().kind().name(), id.producer().subject().value(),
                    id.kind().name(), id.sequence(), channel, name, source == null ? "" : source.value(), destination == null ? "" : destination.value(),
                    expense, supply, moved, start, finish));
        }
        lastTick = now;
        last = next;
        return next;
    }

    long produced(String item) {
        var history = totals.get(item);
        return history == null ? 0 : history.produced;
    }

    String receipts() {
        var result = new StringBuilder();
        for (var line : journal) result.append(ScenarioRun.JSON.toJson(line)).append('\n');
        return result.toString();
    }

    String balance(ResourceStockState end) {
        if (!last.owner().equals(end.owner()) || !last.resources().equals(end.resources()))
            throw new IllegalStateException("closing custody differs from the last receipt");
        var ending = read(end);
        var csv = new StringBuilder("home,item,opening,extracted,produced,burned,processInputs,eaten,internalVolume,closing,unexplained\n");
        for (var entry : totals.entrySet()) {
            var item = entry.getKey();
            var values = entry.getValue();
            long start = opening.getOrDefault(item, 0L), close = ending.getOrDefault(item, 0L);
            long drift = start + values.extracted + values.produced - values.burned - values.processed - values.consumed - close;
            if (drift != 0) throw new IllegalStateException("open material balance for " + item);
            csv.append(end.owner().subject().value()).append(',').append(item).append(',').append(start)
                    .append(',').append(values.extracted).append(',').append(values.produced).append(',').append(values.burned)
                    .append(',').append(values.processed).append(',').append(values.consumed).append(',').append(values.moved)
                    .append(',').append(close).append(',').append(drift).append('\n');
        }
        return csv.toString();
    }
}
