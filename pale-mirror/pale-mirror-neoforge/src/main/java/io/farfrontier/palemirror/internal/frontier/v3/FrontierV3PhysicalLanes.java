package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/** Independent ordered native continuations, serviced serially by the same owner.
 * A long ordinary suffix cannot postpone the next responsive round. Both retain
 * once-per-native-tick invocation bounds and the same hard persistence gate. */
final class FrontierV3PhysicalLanes {
    private final FrontierV3PhysicalPass responsive, ordinary;
    private boolean responsiveFirst = true, running;

    FrontierV3PhysicalLanes(LongSupplier clock) {
        responsive = new FrontierV3PhysicalPass(clock);
        ordinary = new FrontierV3PhysicalPass(clock);
    }
    boolean begin(long nativeTick) {
        if (running) throw new IllegalStateException("physical tick changed inside service turn");
        boolean opened = responsive.begin(nativeTick);
        if (ordinary.begin(nativeTick) != opened) throw new IllegalStateException("physical service tick mismatch");
        return opened;
    }
    boolean current(long nativeTick) { return responsive.current(nativeTick) && ordinary.current(nativeTick); }
    long elapsed() { return responsive.elapsed() + ordinary.elapsed(); }

    void run(int responsiveStages, int ordinaryStages, BooleanSupplier admitted,
             IntConsumer responsiveWork, IntConsumer ordinaryWork) {
        if (running) throw new IllegalStateException("reentrant physical service turn");
        if (!admitted.getAsBoolean()) return;
        boolean first = responsiveFirst;
        responsiveFirst = !responsiveFirst;
        running = true;
        try {
            // Alternate first opportunity on actual owner admission. A stream
            // of required writes in either service cannot monopolize the gate.
            if (first) responsive.run(responsiveStages, admitted, responsiveWork);
            ordinary.run(ordinaryStages, admitted, ordinaryWork);
            if (!first) responsive.run(responsiveStages, admitted, responsiveWork);
        } finally { running = false; }
    }
}
