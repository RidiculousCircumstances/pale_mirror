package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierValueCodec.*;

/** Exact account, reservation and budget grammar owned by finance snapshots. */
final class EconomicLedgerCodec {
    private EconomicLedgerCodec() { }
    static void writeEconomicLedger(DataOutputStream output, EconomicLedger ledger) throws IOException {
        writeCount(output, ledger.accounts().size());
        for (EconomicAccount account : ledger.accounts().values().stream().sorted(Comparator.comparing(EconomicAccount::ownerId)).toList()) {
            writeString(output, account.ownerId().value()); output.writeByte(account.ownerKind().wireTag()); output.writeByte(account.status().wireTag());
            output.writeLong(account.balance().raw()); output.writeLong(account.creditLimit().raw());
            output.writeLong(account.turnover().openingBalance().raw());
            output.writeLong(account.turnover().received().raw()); output.writeLong(account.turnover().paid().raw());
        }
        writeCount(output, ledger.reservations().size());
        for (FinancialReservation reservation : ledger.reservations().values().stream().sorted(Comparator.comparing(FinancialReservation::id)).toList()) {
            writeString(output, reservation.id().value()); writeString(output, reservation.payerId().value()); writeString(output, reservation.payeeId().value());
            writeString(output, reservation.reasonId().value()); output.writeLong(reservation.amount().raw());
            output.writeBoolean(reservation.budgetId().isPresent());
            if (reservation.budgetId().isPresent()) writeString(output, reservation.budgetId().orElseThrow().value());
        }
        writeCount(output, ledger.budgets().size());
        for (var budget : ledger.budgets().values().stream().sorted(Comparator.comparing(FinancialBudget::id)).toList()) {
            writeString(output, budget.id().value()); writeString(output, budget.payerId().value());
            output.writeByte(switch (budget.ownerKind()) { case TRANSPORT_MISSION -> 1; });
            writeString(output, budget.ownerId().value()); output.writeLong(budget.remaining().raw());
        }
    }
    static EconomicLedger readEconomicLedger(DataInputStream input, boolean reservationsPresent) throws IOException {
        Map<SubjectId, EconomicAccount> accounts = new LinkedHashMap<>();
        for (int index = 0, count = readCount(input); index < count; index++) {
            SubjectId owner = new SubjectId(readString(input)); int kind = input.readUnsignedByte(); int status = input.readUnsignedByte();
            if (kind >= EconomicOwnerKind.values().length || status >= EconomicAccountStatus.values().length
                    || accounts.put(owner, new EconomicAccount(owner, FrontierWireTags.require(EconomicOwnerKind.class, kind), FrontierWireTags.require(EconomicAccountStatus.class, status),
                    new FixedScalar(input.readLong()), new FixedScalar(input.readLong()),
                    new FinancialTurnover(new FixedScalar(input.readLong()), new FixedScalar(input.readLong()),
                            new FixedScalar(input.readLong())))) != null) {
                throw new IllegalArgumentException("invalid or duplicate economic account");
            }
        }
        Map<SubjectId, FinancialReservation> reservations = new LinkedHashMap<>();
        if (reservationsPresent) {
            for (int index = 0, count = readCount(input); index < count; index++) {
                SubjectId id = new SubjectId(readString(input)); FinancialReservation reservation = new FinancialReservation(id,
                        new SubjectId(readString(input)), new SubjectId(readString(input)), new SubjectId(readString(input)), new FixedScalar(input.readLong()),
                        input.readBoolean() ? Optional.of(new SubjectId(readString(input))) : Optional.empty());
                if (reservations.put(id, reservation) != null) throw new IllegalArgumentException("duplicate financial reservation");
            }
        }
        Map<SubjectId, FinancialBudget> budgets = new LinkedHashMap<>();
        for (int index = 0, count = readCount(input); index < count; index++) {
            var id = new SubjectId(readString(input)); var payer = new SubjectId(readString(input));
            var ownerKind = switch (input.readUnsignedByte()) { case 1 -> FinancialBudget.OwnerKind.TRANSPORT_MISSION;
                default -> throw new IllegalArgumentException("unknown financial budget owner tag"); };
            var budget = new FinancialBudget(id, payer, ownerKind, new SubjectId(readString(input)), new FixedScalar(input.readLong()));
            if (budgets.putIfAbsent(id, budget) != null) throw new IllegalArgumentException("duplicate financial budget");
        }
        return new EconomicLedger(accounts, reservations, budgets);
    }
}
