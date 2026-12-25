package io.farfrontier.palemirror.internal.frontier.v3;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ResponsiveWorkTest {
    @Test void deniedPublicationDoesNotConsumeOrLoseAnExactReadyJob() {
        var queue=new FrontierV3ResponsiveWork();var calls=new AtomicInteger();
        queue.offer("strike",()->{calls.incrementAndGet();return true;});
        queue.drain(1,100,()->0,()->false);
        assertEquals(0,calls.get());assertEquals(1,queue.size());
        queue.drain(1,100,()->0,()->true);
        assertEquals(1,calls.get());assertEquals(0,queue.size());
    }
    @Test void receiptRetriesRotateAndShareOneAllowanceAcrossCallbacks() {
        var queue=new FrontierV3ResponsiveWork();var blocked=new AtomicInteger();var served=new AtomicInteger();
        queue.offer("blocked",()->{blocked.incrementAndGet();return false;});
        queue.offer("ready",()->{served.incrementAndGet();return true;});
        queue.drain(1,100,()->0,()->true);
        assertEquals(1,blocked.get());assertEquals(1,served.get());
        for(int i=0;i<100;i++)queue.drain(1,100,()->0,()->true);
        assertEquals(FrontierV3ResponsiveWork.MAX_PER_TICK-1,blocked.get());
        int before=blocked.get();
        queue.drain(1,100,()->0,()->true);assertEquals(before,blocked.get());
        queue.drain(2,100,()->0,()->true);assertEquals(before+1,blocked.get());
    }
    @Test void slowOwnerCannotBorrowAFreshBudgetFromEachReadinessCallback() {
        var queue=new FrontierV3ResponsiveWork();var clock=new AtomicLong();var calls=new AtomicInteger();
        queue.offer(1,()->{clock.addAndGet(10);calls.incrementAndGet();return true;});
        queue.offer(2,()->{calls.incrementAndGet();return true;});
        queue.drain(1,5,clock::get,()->true);
        queue.drain(1,5,clock::get,()->true);
        assertEquals(1,calls.get());assertEquals(1,queue.size());
        queue.drain(2,5,clock::get,()->true);assertEquals(2,calls.get());
    }
    @Test void workerNotificationNeverExecutesWorkAndCapacityOrEpochLossLeavesNoGhost() throws Exception {
        var queue=new FrontierV3ResponsiveWork();var calls=new AtomicInteger();
        var worker=new Thread(()->queue.offer(0,()->{calls.incrementAndGet();return true;}));
        worker.start();worker.join();assertEquals(0,calls.get());
        assertFalse(queue.offer(0,()->{fail("duplicate must not replace exact work");return true;}));
        for(int i=1;i<FrontierV3ResponsiveWork.MAX_PENDING;i++)assertTrue(queue.offer(i,()->true));
        assertFalse(queue.offer(-1,()->true));
        queue.close();queue.drain(1,100,()->0,()->true);
        assertEquals(0,calls.get());assertEquals(0,queue.size());assertFalse(queue.offer(1,()->true));
    }
}
