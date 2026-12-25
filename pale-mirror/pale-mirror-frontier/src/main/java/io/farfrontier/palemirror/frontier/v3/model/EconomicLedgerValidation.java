package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.*;

/** One computing-thread image of successful economic checks. Changed counterparties,
 * absent budgets and per-payer totals remain dependencies of unchanged holds.
 * No world, execution authority or economic choice is retained here. */
final class EconomicLedgerValidation {
    private record Image(Map<SubjectId, EconomicAccount> accounts, Map<SubjectId, FinancialReservation> reservations,
            Map<SubjectId, FinancialBudget> budgets) { }
    private static final ThreadLocal<Image> CURRENT = new ThreadLocal<>();
    private static final ImmutableGroupView<SubjectId, FinancialReservation, SubjectId> COUNTERPARTIES = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, FinancialReservation, SubjectId> SOURCE_BUDGETS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, FinancialReservation, SubjectId> PURCHASES = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, FinancialBudget, SubjectId> BUDGETS = new ImmutableGroupView<>();
    private EconomicLedgerValidation() { }

    static void validate(Map<SubjectId, EconomicAccount> accounts, Map<SubjectId, FinancialReservation> reservations,
            Map<SubjectId, FinancialBudget> budgets) {
        var previous = CURRENT.get();
        try {
            var accountKeys = new HashSet<SubjectId>();
            var reservationKeys = new HashSet<SubjectId>();
            var budgetKeys = new HashSet<SubjectId>();
            var payers = new HashSet<SubjectId>();
            if (ImmutableInvariantCheck.fullAudit() || previous == null) {
                accountKeys.addAll(accounts.keySet()); reservationKeys.addAll(reservations.keySet()); budgetKeys.addAll(budgets.keySet());
                reservations.values().forEach(r -> payers.add(r.payerId())); budgets.values().forEach(b -> payers.add(b.payerId()));
            } else {
                ImmutableMapChanges.forEachIdentityChangedKey(previous.accounts(), accounts, accountKeys::add);
                ImmutableMapChanges.forEachIdentityChangedKey(previous.reservations(), reservations, reservationKeys::add);
                ImmutableMapChanges.forEachIdentityChangedKey(previous.budgets(), budgets, budgetKeys::add);
                payers.addAll(accountKeys);
                for (var key : reservationKeys) {
                    var before = previous.reservations().get(key); var after = reservations.get(key);
                    if (before != null) payers.add(before.payerId()); if (after != null) payers.add(after.payerId());
                    // The same nominal ID cannot become both a budget and a purchase.
                    if (budgets.containsKey(key)) budgetKeys.add(key);
                }
                for (var key : budgetKeys) {
                    var before = previous.budgets().get(key); var after = budgets.get(key);
                    if (before != null) payers.add(before.payerId()); if (after != null) payers.add(after.payerId());
                    SOURCE_BUDGETS.unorderedRows(EconomicLedger.class, reservations,
                            r -> r.budgetId().map(Set::of).orElseGet(Set::of), key).forEach(r -> reservationKeys.add(r.id()));
                }
                for (var key : accountKeys) {
                    COUNTERPARTIES.unorderedRows(EconomicLedger.class, reservations,
                            r -> r.payerId().equals(r.payeeId()) ? Set.of(r.payerId()) : Set.of(r.payerId(), r.payeeId()), key)
                            .forEach(r -> reservationKeys.add(r.id()));
                    BUDGETS.unorderedRows(EconomicLedger.class, budgets, b -> Set.of(b.payerId()), key).forEach(b -> budgetKeys.add(b.id()));
                }
            }
            for (var key : accountKeys) {
                var account = accounts.get(key);
                if (account != null && !key.equals(account.ownerId()))
                    throw new IllegalArgumentException("economic account key must match owner identity");
            }
            for (var key : reservationKeys) {
                var reservation = reservations.get(key); if (reservation == null) continue;
                var payer = accounts.get(reservation.payerId()); var payee = accounts.get(reservation.payeeId());
                if (!key.equals(reservation.id()) || payer == null || payee == null)
                    throw new IllegalArgumentException("financial reservation must retain its identity and registered counterparties");
                if (payer.ownerKind() == EconomicOwnerKind.RESIDENT || payee.ownerKind() == EconomicOwnerKind.RESIDENT)
                    throw new IllegalArgumentException("resident resource-title registration cannot participate in monetary reservations");
                if (reservation.budgetId().isPresent()) {
                    var budget = budgets.get(reservation.budgetId().orElseThrow());
                    if (budget == null || !budget.payerId().equals(reservation.payerId()))
                        throw new IllegalArgumentException("purchase lost its declared source budget");
                }
            }
            for (var key : budgetKeys) {
                var budget = budgets.get(key); if (budget == null) continue;
                var payer = accounts.get(budget.payerId());
                if (!key.equals(budget.id()) || reservations.containsKey(key) || payer == null || payer.ownerKind() == EconomicOwnerKind.RESIDENT)
                    throw new IllegalArgumentException("financial budget requires a registered non-resident treasury");
            }
            for (var key : payers) {
                var held = FixedScalar.ZERO;
                for (var hold : PURCHASES.unorderedRows(EconomicLedger.class, reservations, r -> Set.of(r.payerId()), key)) held = held.plus(hold.amount());
                for (var budget : BUDGETS.unorderedRows(EconomicLedger.class, budgets, b -> Set.of(b.payerId()), key)) held = held.plus(budget.remaining());
                var payer = accounts.get(key);
                if (held.raw() > 0 && (payer == null || held.compareTo(payer.balance().plus(payer.creditLimit())) > 0))
                    throw new IllegalArgumentException("retained financial commitments exceed their treasury: " + key.value());
            }
            CURRENT.set(new Image(accounts, reservations, budgets));
        } catch (RuntimeException | Error failure) { CURRENT.remove(); throw failure; }
    }
}
