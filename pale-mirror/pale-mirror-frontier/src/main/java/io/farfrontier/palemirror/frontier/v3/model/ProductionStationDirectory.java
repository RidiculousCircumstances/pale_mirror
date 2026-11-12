package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Read-only installation lookup over exact container declarations. It grants
 * no operability, service access, materials or runtime machine authority. */
public final class ProductionStationDirectory {
    private static final ImmutableInputView<Map<SubjectId, ContainerRecord>> VIEW = new ImmutableInputView<>();
    private static final ImmutableGroupView<SubjectId, ContainerRecord, SubjectId> STATIONS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, ContainerRecord, SubjectId> FACILITIES = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, ContainerRecord, SubjectId> OWNERS = new ImmutableGroupView<>();
    private static Map<SubjectId, ContainerRecord> read(ExactInventory inventory) {
        return VIEW.get(List.of(inventory.containers()), () -> {
            var stations = new HashMap<SubjectId, ContainerRecord>();
            inventory.containers().values().forEach(record -> record.productionStation().ifPresent(station -> {
                if (stations.putIfAbsent(station.id(), record) != null)
                    throw new IllegalArgumentException("duplicate installed station identity");
            }));
            return Map.copyOf(stations);
        });
    }
    /** The facility retains its declared settlement relationship; economic title
     * and directory membership do not select an execution owner. */
    public static SubjectId settlement(FrontierBootstrap bootstrap, ProductionStationSpec station) {
        return FrontierWorldStateSupport.structureById(bootstrap, station.facilityId()).settlementId();
    }
    public static ContainerRecord require(ExactInventory inventory, SubjectId station) {
        var records = STATIONS.unorderedRows(STATIONS, inventory.containers(), record -> record.productionStation()
                .map(spec -> Set.of(spec.id())).orElse(Set.of()), station);
        if (records.isEmpty()) throw new IllegalArgumentException("missing installed station identity");
        if (records.size() != 1) throw new IllegalArgumentException("duplicate installed station identity");
        return records.getFirst();
    }
    /** Exact nominal station directory for dependency readers; no operability grant. */
    static Map<SubjectId, ContainerRecord> declarations(ExactInventory inventory) { return read(inventory); }
    public static List<ContainerRecord> inFacility(ExactInventory inventory, SubjectId facility) {
        return FACILITIES.unorderedRows(FACILITIES, inventory.containers(), record -> record.productionStation()
                .map(spec -> Set.of(spec.facilityId())).orElse(Set.of()), facility);
    }
    /** Producer order is retained; current operability and access remain caller checks. */
    public static List<ContainerRecord> owned(ExactInventory inventory, SubjectId owner) {
        return OWNERS.rows(OWNERS, inventory.containers(), record -> record.productionStation()
                .map(spec -> Set.of(record.ownerId())).orElse(Set.of()), owner);
    }
    private ProductionStationDirectory() { }
}
