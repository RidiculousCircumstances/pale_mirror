package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Short native custody across an owner reply. acquire retains already FULL
 * columns; request gives an active source operation its own asynchronous FULL
 * demand through Minecraft tickets. Neither grants source preimages.
 * A retained operation owns its tickets until terminal/unused cancellation or
 * world-host close. Expiry could let a chunk load wait on the main operation
 * that is itself blocked by that load. No actor or work history lives here. */
final class FrontierV3NativeSourceLease {
    private static final TicketType<UUID> TYPE = TicketType.create("pale_mirror_source_execution", UUID::compareTo);
    private record Lease(UUID ticket, Set<ChunkPos> columns) { }
    private final CanonicalOwnerId owner;
    private final Runnable ready;
    private record WaitKey(FrontierV3NativeSourceLease lease, UUID operation) { }
    private final Map<UUID, Lease> leases = new HashMap<>();
    FrontierV3NativeSourceLease(CanonicalOwnerId owner, Runnable ready) {
        this.owner=Objects.requireNonNull(owner); this.ready=Objects.requireNonNull(ready);
    }
    boolean acquire(ServerLevel level, UUID operation, Collection<BlockPos> footprint) {
        if (footprint.isEmpty() || footprint.stream().anyMatch(pos -> FrontierV3LoadedWorld.chunk(level,pos)==null)) return false;
        return request(level, operation, footprint);
    }
    /** The caller owns a current native-source operation, not a speculative
     * survey. Ticket admission is asynchronous; no getChunk/managedBlock here.
     * Its normal operation retention/retirement also owns a pending ticket. */
    boolean request(ServerLevel level, UUID operation, Collection<BlockPos> footprint) {
        return request(level, operation, footprint, ready);
    }
    boolean request(ServerLevel level, UUID operation, Collection<BlockPos> footprint, Runnable continuation) {
        if (footprint.isEmpty()) throw new IllegalArgumentException("native source demand requires a finite footprint");
        var columns=new HashSet<ChunkPos>(); footprint.forEach(pos -> columns.add(new ChunkPos(pos)));
        var ticket=UUID.nameUUIDFromBytes((owner.toString()+"/"+operation).getBytes(StandardCharsets.UTF_8));
        var lease=new Lease(ticket,Set.copyOf(columns));var prior=leases.putIfAbsent(operation,lease);
        if(prior!=null && !prior.equals(lease))throw new IllegalStateException("native source execution changed its leased footprint");
        if(prior==null)columns.forEach(column -> {
            level.getChunkSource().addRegionTicket(TYPE,column,0,ticket);
            if (FrontierV3ChunkTrace.enabled())
                FrontierV3ChunkTrace.record(level,column,"SOURCE_REQUEST",null,owner.toString(),operation.toString());
        });
        var host = Objects.requireNonNull(FrontierV3PersistentHosts.get(level.getServer()), "native source lease has no world host");
        var missing = new HashSet<ChunkPos>();
        columns.stream().filter(column -> level.getChunkSource().getChunkNow(column.x, column.z) == null).forEach(missing::add);
        host.sourceReadiness().await(new WaitKey(this, operation), missing, continuation);
        return missing.isEmpty();
    }
    void retain(ServerLevel level, Set<UUID> operations) {
        for(var iterator=leases.entrySet().iterator();iterator.hasNext();) {
            var entry=iterator.next();if(operations.contains(entry.getKey()))continue;
            var host=FrontierV3PersistentHosts.get(level.getServer());
            if(host!=null)host.sourceReadiness().cancel(new WaitKey(this,entry.getKey()));
            var lease=entry.getValue();lease.columns().forEach(column -> {
                level.getChunkSource().removeRegionTicket(TYPE,column,0,lease.ticket());
                if (FrontierV3ChunkTrace.enabled())
                    FrontierV3ChunkTrace.record(level,column,"SOURCE_RELEASE",null,owner.toString(),entry.getKey().toString());
            });iterator.remove();
        }
    }
}
