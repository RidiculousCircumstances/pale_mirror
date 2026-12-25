package io.farfrontier.palemirror.frontier.v3.model.ownership;

/** Read-only interpretation of the same exact native reply used by consumers.
 * No native work, result history, acknowledgement or timeout is created here. */
public final class ResourceStockNativeResponses {
    private ResourceStockNativeResponses() { }
    public enum Outcome { NOT_ADMITTED, IN_FLIGHT, APPLIED, NOT_APPLIED, AWAITING_RELEASE, RELEASED }
    public static Outcome observe(OwnerNativeEffectDependency expected, ResourceStockState stock) {
        if (!expected.producer().equals(stock.owner())) throw new IllegalArgumentException("foreign native effect response");
        var request = stock.nativeEffects().intention(expected.intent()).orElse(null);
        if (request != null && !request.effect().equals(expected.effect()))
            throw new IllegalArgumentException("native intention changed under retained identity");
        if (expected.phase() == OwnerNativeEffectDependency.Phase.RELEASED)
            return request == null ? Outcome.RELEASED : Outcome.AWAITING_RELEASE;
        if (request == null) return Outcome.NOT_ADMITTED;
        var terminal = stock.nativeEffects().closed().get(request.operation().sequence());
        if (terminal == null) return Outcome.IN_FLIGHT;
        return terminal instanceof ResourceStockNativeChange.Closed closed && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED
                ? Outcome.APPLIED : Outcome.NOT_APPLIED;
    }
    public static boolean ready(OwnerNativeEffectDependency expected, ResourceStockState stock) {
        return ready(observe(expected, stock));
    }
    public static boolean ready(Outcome result) {
        return result == Outcome.APPLIED || result == Outcome.NOT_APPLIED || result == Outcome.RELEASED;
    }
}
