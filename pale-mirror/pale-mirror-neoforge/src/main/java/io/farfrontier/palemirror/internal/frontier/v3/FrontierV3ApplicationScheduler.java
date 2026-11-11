package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import java.util.*;

/** Writer-only CPU ledger. Worker service cannot buy writer credit. Unknown
 * preparation is represented by an explicit kernel admission resource, never
 * by a guessed settlement or a business-owner fallback. */
final class FrontierV3ApplicationScheduler {
    private sealed interface Owner permits Prepared,Admission { }
    private record Prepared(ScheduledExecutionOwner owner) implements Owner { }
    private enum Admission implements Owner { INSTANCE }
    private final CpuServiceScheduler<Owner> scheduler=new CpuServiceScheduler<>(9,12289);
    private final Thread writer=Thread.currentThread();
    ScheduledApplicationTurn select(List<ScheduledApplicationTurn.Candidate> candidates) {
        if(Thread.currentThread()!=writer)throw new IllegalStateException("application arbitration off writer thread");
        var heads=new LinkedHashMap<CpuServiceScheduler.Request<Owner>,ScheduledApplicationTurn.Candidate>();
        for(var candidate:candidates) {
            Owner owner;
            CpuServiceScheduler.Service service;
            switch(candidate) {
                case ScheduledApplicationTurn.Admission admission -> { owner=Admission.INSTANCE;service=CpuServiceScheduler.Service.ORDINARY; }
                case ScheduledApplicationTurn.Prepared prepared -> {
                    owner=new Prepared(prepared.owner());
                    service=switch(prepared.service()) {
                        case RESPONSIVE->CpuServiceScheduler.Service.COMBAT;
                        case ORDINARY->CpuServiceScheduler.Service.ORDINARY;
                        case BACKGROUND->CpuServiceScheduler.Service.BACKGROUND;
                    };
                }
            }
            var request=new CpuServiceScheduler.Request<>(owner,service,1);
            heads.merge(request,candidate,(a,b)->a.action().compareTo(b.action())<=0?a:b);
        }
        var lease=scheduler.select(List.copyOf(heads.keySet())).orElseThrow();
        var selected=heads.get(lease.request());
        long began=FrontierV3CpuTime.read();
        return new ScheduledApplicationTurn() {
            private boolean closed;
            public Candidate selected() { return selected; }
            public void close() {
                if(Thread.currentThread()!=writer)throw new IllegalStateException("application return off writer thread");
                if(closed)throw new IllegalStateException("application service already returned");
                closed=true;scheduler.complete(lease,FrontierV3CpuTime.read()-began);
            }
        };
    }
    CpuServiceScheduler.Snapshot snapshot() { return scheduler.snapshot(); }
}
