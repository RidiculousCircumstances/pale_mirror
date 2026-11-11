package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Read-only installation lookup over exact container declarations. It grants
 * no operability, service access, materials or runtime machine authority. */
public final class ProductionStationDirectory {
    private record Index(Map<SubjectId, ContainerRecord> stations, Map<SubjectId, List<ContainerRecord>> facilities,
                         Map<SubjectId, List<ContainerRecord>> owners) { }
    private static final ImmutableInputView<Index> VIEW = new ImmutableInputView<>();
    private static Index read(ExactInventory inventory) {
        return VIEW.get(List.of(inventory.containers()), () -> {
            var stations = new HashMap<SubjectId, ContainerRecord>(); var facilities = new HashMap<SubjectId, List<ContainerRecord>>();
            var owners = new HashMap<SubjectId, List<ContainerRecord>>();
            inventory.containers().values().forEach(record -> record.productionStation().ifPresent(station -> {
                if (stations.putIfAbsent(station.id(), record) != null)
                    throw new IllegalArgumentException("duplicate installed station identity");
                facilities.computeIfAbsent(station.facilityId(), ignored -> new ArrayList<>()).add(record);
                owners.computeIfAbsent(record.ownerId(), ignored -> new ArrayList<>()).add(record);
            }));
            facilities.replaceAll((facility, records) -> List.copyOf(records));
            owners.replaceAll((owner, records) -> List.copyOf(records));
            return new Index(Map.copyOf(stations), Map.copyOf(facilities), Map.copyOf(owners));
        });
    }
    /** The facility retains its declared settlement relationship; economic title
     * and directory membership do not select an execution owner. */
    public static SubjectId settlement(FrontierBootstrap bootstrap, ProductionStationSpec station) {
        return FrontierWorldStateSupport.structureById(bootstrap, station.facilityId()).settlementId();
    }
    public static ContainerRecord require(ExactInventory inventory, SubjectId station) {
        var record = read(inventory).stations().get(station);
        if (record == null) throw new IllegalArgumentException("missing installed station identity");
        return record;
    }
    /** Exact nominal station directory for dependency readers; no operability grant. */
    static Map<SubjectId, ContainerRecord> declarations(ExactInventory inventory) { return read(inventory).stations(); }
    public static List<ContainerRecord> inFacility(ExactInventory inventory, SubjectId facility) {
        return read(inventory).facilities().getOrDefault(facility, List.of());
    }
    /** Producer order is retained; current operability and access remain caller checks. */
    public static List<ContainerRecord> owned(ExactInventory inventory, SubjectId owner) {
        return read(inventory).owners().getOrDefault(owner, List.of());
    }
    private ProductionStationDirectory() { }
}
