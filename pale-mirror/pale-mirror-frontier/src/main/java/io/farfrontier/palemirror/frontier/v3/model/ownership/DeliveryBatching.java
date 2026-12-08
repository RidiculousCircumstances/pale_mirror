package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.math.BigInteger;

/** Compare useful release and carrying work in a common time/distance unit.
 * This grants neither a route nor permission to take any item. */
public final class DeliveryBatching {
    private DeliveryBatching() { }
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
