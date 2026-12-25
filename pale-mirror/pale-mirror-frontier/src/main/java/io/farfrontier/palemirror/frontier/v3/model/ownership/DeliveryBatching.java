package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.math.BigInteger;

/** Compare useful release and carrying work in a common time/distance unit.
 * This grants neither a route nor permission to take any item. */
public final class DeliveryBatching {
    private DeliveryBatching() { }
    /** Do not improve load efficiency by making a sufficient first portion
     * miss its date, or by worsening an already late useful delivery. An
     * insufficient first stop cannot release the consumer on its own. */
    public static boolean keepsUsefulDeadline(int first, int useful, long directTicks, long gatheredTicks, long remainingTicks) {
        if (first < 1 || useful < 1 || directTicks < 1 || gatheredTicks < 1) throw new IllegalArgumentException("invalid delivery timing");
        return first < useful || gatheredTicks <= Math.max(directTicks, remainingTicks);
    }
    public static boolean worthwhile(int first, int combined, int useful, long direct, long gathered) {
        if (first < 1 || combined <= first || combined > 64 || useful < 1 || useful > 64 || direct < 1 || gathered < 1)
            throw new IllegalArgumentException("invalid delivery alternatives");
        // An incomplete first portion cannot release the consumer. Compare the
        // combined visit with the number of separate visits needed to do so.
        if (first < useful && combined >= useful)
            return BigInteger.valueOf(gathered).compareTo(BigInteger.valueOf(direct).multiply(BigInteger.valueOf(Math.ceilDiv(useful, first)))) <= 0;
        return BigInteger.valueOf(gathered).multiply(BigInteger.valueOf(first))
                .compareTo(BigInteger.valueOf(direct).multiply(BigInteger.valueOf(combined))) <= 0;
    }
}
