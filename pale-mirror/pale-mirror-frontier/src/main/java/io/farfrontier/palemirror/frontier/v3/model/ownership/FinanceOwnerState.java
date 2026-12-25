package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One authority for the existing money ledger, not a world/market planner.
 * Retains one active or latest terminal hold per independent consumer. */
public record FinanceOwnerState(CanonicalOwnerId owner, long revision, EconomicLedger ledger, Map<CanonicalOwnerId, FinanceChange> receipts) {
    public FinanceOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(ledger); receipts = Map.copyOf(receipts);
        if (owner.kind() != CanonicalOwnerId.Kind.FINANCE || revision < 0 || receipts.size() > 2 * SimulationCapacity.MAX_SETTLEMENTS
                || receipts.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().operation().producer()) || !owner.equals(entry.getValue().target())))
            throw new IllegalArgumentException("finance owner scope or bounded receipt identity changed");
        for (var receipt : receipts.values()) {
            boolean held = receipt.reservation().equals(ledger.reservations().get(receipt.reservation().id()));
            if ((receipt instanceof FinanceChange.Hold) != held) throw new IllegalArgumentException("finance receipt contradicts its exact money hold");
        }
        if (ledger.reservations().size() != receipts.values().stream().filter(value -> value instanceof FinanceChange.Hold).count())
            throw new IllegalArgumentException("money hold lost its consumer receipt");
    }
    public boolean accepted(FinanceChange change) { return change.equals(receipts.get(change.operation().producer())); }
    public FinanceOwnerState apply(FinanceChange change) {
        if (!owner.equals(change.target())) throw new IllegalArgumentException("foreign finance target");
        if (accepted(change)) return this;
        var prior = receipts.get(change.operation().producer()); var money = ledger;
        if (change instanceof FinanceChange.Hold) {
            if (prior != null && (prior instanceof FinanceChange.Hold || prior.operation().sequence() >= change.operation().sequence()))
                throw new IllegalArgumentException("financial consumer still holds funds or repeated an old sequence");
            money = ledger.reserve(change.reservation());
        } else {
            if (!(prior instanceof FinanceChange.Hold) || prior.operation().sequence() != change.operation().sequence() || !prior.reservation().equals(change.reservation()))
                throw new IllegalArgumentException("financial completion lost its exact active hold");
            if (change instanceof FinanceChange.Settle settle) {
                money = settle.paid().raw() == 0 ? ledger : ledger.settlePortion(change.reservation().id(), settle.paid());
                if (money.reservations().containsKey(change.reservation().id())) money = money.release(change.reservation().id());
            } else money = ledger.release(change.reservation().id());
        }
        return new FinanceOwnerState(owner, Math.incrementExact(revision), money, ImmutableLookupMap.withEntry(receipts, change.operation().producer(), change));
    }
}
