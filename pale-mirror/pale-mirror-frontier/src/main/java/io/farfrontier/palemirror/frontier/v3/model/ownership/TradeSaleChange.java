package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** Addressed seller consent. It owns commercial availability, not inventory. */
public record TradeSaleChange(TradeAgreement agreement, Action action, long atTick) {
    public enum Action {
        RESERVE(1), COMPLETE(2), CANCEL(3);
        private final int tag; Action(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Action require(int tag) { for (var a : values()) if (a.tag == tag) return a; throw new IllegalArgumentException("unknown sale consent action"); }
    }
    public TradeSaleChange { Objects.requireNonNull(agreement); Objects.requireNonNull(action); if (atTick < 0) throw new IllegalArgumentException("negative sale instant"); }
}
