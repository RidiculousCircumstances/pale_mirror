package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Short native custody across an owner reply. Acquires only already FULL
 * columns; never generates terrain or substitutes for source preimages.
 * Tickets expire if the adapter stops advancing, and terminal replies release
 * them immediately. No actor, resource ownership or work history lives here. */
final class FrontierV3NativeSourceLease {
    private static final TicketType<UUID> TYPE = TicketType.create("pale_mirror_source_execution", UUID::compareTo, 200);
    private record Lease(UUID ticket, Set<ChunkPos> columns) { }
    private final CanonicalOwnerId owner;
    private final Map<UUID, Lease> leases = new HashMap<>();
    FrontierV3NativeSourceLease(CanonicalOwnerId owner) { this.owner=Objects.requireNonNull(owner); }
    boolean acquire(ServerLevel level, UUID operation, Collection<BlockPos> footprint) {
        if (footprint.isEmpty() || footprint.stream().anyMatch(pos -> FrontierV3LoadedWorld.chunk(level,pos)==null)) return false;
        var columns=new HashSet<ChunkPos>(); footprint.forEach(pos -> columns.add(new ChunkPos(pos)));
        var ticket=UUID.nameUUIDFromBytes((owner.toString()+"/"+operation).getBytes(StandardCharsets.UTF_8));
        var lease=new Lease(ticket,Set.copyOf(columns));var prior=leases.putIfAbsent(operation,lease);
        if(prior!=null && !prior.equals(lease))throw new IllegalStateException("native source execution changed its leased footprint");
        columns.forEach(column -> level.getChunkSource().addRegionTicket(TYPE,column,0,ticket));
        return true;
    }
    void renew(ServerLevel level) {
        leases.values().forEach(lease -> lease.columns().forEach(column -> level.getChunkSource().addRegionTicket(TYPE,column,0,lease.ticket())));
    }
    void retain(ServerLevel level, Set<UUID> operations) {
        for(var iterator=leases.entrySet().iterator();iterator.hasNext();) {
            var entry=iterator.next();if(operations.contains(entry.getKey()))continue;
            var lease=entry.getValue();lease.columns().forEach(column -> level.getChunkSource().removeRegionTicket(TYPE,column,0,lease.ticket()));iterator.remove();
        }
    }
}
