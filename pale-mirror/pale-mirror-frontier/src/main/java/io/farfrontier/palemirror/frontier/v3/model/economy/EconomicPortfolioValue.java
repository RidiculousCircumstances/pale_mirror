package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import java.util.*;

/** Advice over one captured physical portfolio. Forecast receipts never grant spending authority. */
public record EconomicPortfolioValue(long capturedTick, long horizon,
        ProductionChainAllocation.Expenditure production, List<CashFlow> cash) {
    public enum Direction { RECEIPT, PAYMENT }
    public enum Timing { QUOTED_ARRIVAL, PRODUCTION_RELEASE, UNRESOLVED }
    public record CashFlow(String quote, Direction direction, long amount, Optional<Long> atTick, Timing timing) {
        public CashFlow {
            Objects.requireNonNull(quote); Objects.requireNonNull(direction); Objects.requireNonNull(atTick); Objects.requireNonNull(timing);
            if (quote.isBlank() || amount < 0 || atTick.stream().anyMatch(tick -> tick < 0)
                    || atTick.isEmpty() != (timing == Timing.UNRESOLVED)) throw new IllegalArgumentException("invalid forecast cash flow");
        }
    }
    public EconomicPortfolioValue {
        Objects.requireNonNull(production); cash = List.copyOf(cash);
        if (capturedTick < 0 || horizon < 1) throw new IllegalArgumentException("invalid portfolio window");
        var directions = new HashSet<String>();
        if (cash.stream().anyMatch(flow -> !directions.add(flow.direction() + "/" + flow.quote())))
            throw new IllegalArgumentException("duplicate forecast payment or receipt");
    }
    public long receipts() { return cash.stream().filter(flow -> flow.direction() == Direction.RECEIPT).mapToLong(CashFlow::amount).reduce(0, Math::addExact); }
    public long payments() { return cash.stream().filter(flow -> flow.direction() == Direction.PAYMENT).mapToLong(CashFlow::amount).reduce(0, Math::addExact); }
    /** Household service and finite resources are checked by the joint allocator before this tie-break. */
    public long contribution() { return Math.subtractExact(Math.subtractExact(receipts(), payments()), production.total()); }
    public record Difference(long cash, long ownedInputs, long productiveLabour, long operatingExpense,
            long productiveTicks, long contribution, boolean bothCostsOptimal) { }
    public Difference difference(EconomicPortfolioValue withoutTrip) {
        if (capturedTick != withoutTrip.capturedTick || horizon != withoutTrip.horizon)
            throw new IllegalArgumentException("portfolio alternatives have different captured windows");
        return new Difference(Math.subtractExact(Math.subtractExact(receipts(), payments()), Math.subtractExact(withoutTrip.receipts(), withoutTrip.payments())),
                Math.subtractExact(production.ownedInputs(), withoutTrip.production.ownedInputs()),
                Math.subtractExact(production.productiveLabour(), withoutTrip.production.productiveLabour()),
                Math.subtractExact(production.operatingExpense(), withoutTrip.production.operatingExpense()),
                Math.subtractExact(production.productiveTicks(), withoutTrip.production.productiveTicks()),
                Math.subtractExact(contribution(), withoutTrip.contribution()), production.costOptimal() && withoutTrip.production.costOptimal());
    }
}
