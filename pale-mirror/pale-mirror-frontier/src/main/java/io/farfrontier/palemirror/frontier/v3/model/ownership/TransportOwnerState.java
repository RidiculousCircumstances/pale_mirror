package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ImmutableLookupMap;
import io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import java.util.*;

/** The independent mission owner holds roster/finite-asset reservations only;
 * neither resource custody nor participant bodies are duplicated here. */
public record TransportOwnerState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents, Map<SubjectId, TransportAsset> assets,
        Optional<TransportJob> job, Optional<ResourceStockChange> resource, long sequence, Map<CanonicalOwnerId, Long> requests) {
    public TransportOwnerState {
        Objects.requireNonNull(owner); residents = Set.copyOf(residents); assets = Map.copyOf(assets); Objects.requireNonNull(job); Objects.requireNonNull(resource); requests = Map.copyOf(requests);
        if (owner.kind() != CanonicalOwnerId.Kind.TRANSPORT || revision < 0 || sequence < 0 || residents.isEmpty() || residents.size() > SimulationCapacity.MAX_RESIDENTS
                || assets.size() > 1 || assets.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().actorId())
                    || !entry.getValue().homeSettlementId().equals(owner.subject()))) throw new IllegalArgumentException("transport owner lost its declared home or finite fleet");
        if (requests.size() > SimulationCapacity.MAX_SETTLEMENTS || requests.entrySet().stream().anyMatch(entry -> entry.getKey().kind() != CanonicalOwnerId.Kind.TRADE
                || !entry.getKey().world().equals(owner.world()) || entry.getValue() < 1)) throw new IllegalArgumentException("transport request watermark has a foreign producer or invalid sequence");
        var people = residents; var fleet = assets;
        job.ifPresent(value -> {
            value.rest().ifPresent(rest -> rest.require(value));
            if (!value.controller().equals(owner) || value.group().members().stream().anyMatch(member -> !people.contains(member.actorId()) && !fleet.containsKey(member.actorId()))
                    || value.asset().filter(asset -> !asset.equals(fleet.get(asset.actorId()))).isPresent()) throw new IllegalArgumentException("transport job has an undeclared participant or asset reservation");
        });
        for (var asset : assets.values()) if (asset.missionId().isPresent() && job.filter(value -> value.id().equals(asset.missionId().orElseThrow())).isEmpty())
            throw new IllegalArgumentException("finite transport asset reservation outlived its mission");
        resource.ifPresent(value -> { if (!value.operation().producer().equals(owner)) throw new IllegalArgumentException("foreign transport inventory continuation"); });
        if (job.isEmpty() && resource.isPresent()) throw new IllegalArgumentException("transport inventory interaction outlived its mission");
    }
    public static TransportOwnerState fresh(CanonicalOwnerId owner, Set<SubjectId> people, Map<SubjectId, TransportAsset> assets) {
        return new TransportOwnerState(owner, 0, people, assets, Optional.empty(), Optional.empty(), 0, Map.of());
    }
    public record Changed(long predecessor, TransportOwnerState next) {
        public Changed { Objects.requireNonNull(next); if (predecessor < 0 || next.revision() != predecessor + 1) throw new IllegalArgumentException("transport predecessor changed"); }
        public TransportOwnerState apply(TransportOwnerState before) {
            if (before.revision() != predecessor || !before.owner().equals(next.owner()) || !before.residents().equals(next.residents())
                    || !before.assets().keySet().equals(next.assets().keySet())) throw new IllegalArgumentException("transport publication changed its owner or declared roster");
            return next;
        }
    }
    public TransportOwnerState admit(TransportJob mission, long requestSequence) {
        if (requestSequence <= requests.getOrDefault(mission.requester(), 0L) || job.isPresent() || mission.phase() != TransportJob.Phase.ADMITTING || mission.transition() != 1 || mission.rest().isPresent())
            throw new IllegalArgumentException("transport owner already has a mission or retired this request");
        var fleet = assets;
        if (mission.asset().isPresent()) {
            var asset = assets.get(mission.asset().orElseThrow().actorId());
            if (asset == null || !asset.reserve(mission.id()).equals(mission.asset().orElseThrow())) throw new IllegalArgumentException("transport admission lacks its actual free asset");
            fleet = ImmutableLookupMap.withEntry(assets, asset.actorId(), mission.asset().orElseThrow());
        }
        return new TransportOwnerState(owner, revision + 1, residents, fleet, Optional.of(mission), Optional.empty(), Math.incrementExact(sequence),
                ImmutableLookupMap.withEntry(requests, mission.requester(), requestSequence));
    }
    public TransportOwnerState working(TransportJob mission, Optional<ResourceStockChange> request) {
        if (job.isEmpty() || !job.orElseThrow().id().equals(mission.id()) || !job.orElseThrow().requester().equals(mission.requester())
                || !job.orElseThrow().requestId().equals(mission.requestId())) throw new IllegalArgumentException("transport continuation changed its request");
        return new TransportOwnerState(owner, revision + 1, residents, assets, Optional.of(mission), request, sequence, requests);
    }
    public TransportOwnerState approve(TransportAdmission approval) {
        var mission = job.orElseThrow();
        if (mission.phase() != TransportJob.Phase.WAITING_FUNDING || !mission.matchesRequest(approval.mission())
                || requests.getOrDefault(mission.requester(), 0L) != approval.agreement().sequence())
            throw new IllegalArgumentException("funded approval changed its reserved transport request");
        return working(mission.phase(TransportJob.Phase.PROVISIONING), Optional.empty());
    }
    /** Keep a terminal receipt until the exact requester acknowledges it. */
    public TransportOwnerState acknowledged(SubjectId request) {
        var mission = job.orElseThrow();
        if (!mission.requestId().equals(request) || mission.phase() != TransportJob.Phase.COMPLETE && mission.phase() != TransportJob.Phase.LOST || resource.isPresent())
            throw new IllegalArgumentException("transport acknowledgement precedes its terminal receipt");
        var fleet = assets;
        if (mission.asset().isPresent()) {
            var asset = mission.asset().orElseThrow(); fleet = ImmutableLookupMap.withEntry(assets, asset.actorId(), asset.release(mission.id()));
        }
        return new TransportOwnerState(owner, revision + 1, residents, fleet, Optional.empty(), Optional.empty(), sequence, requests);
    }
}
