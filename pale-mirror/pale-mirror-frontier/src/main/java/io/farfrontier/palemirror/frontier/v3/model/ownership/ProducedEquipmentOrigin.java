package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Optional;

/** Common immutable birth identity. A station retains it until the item owner acknowledges it. */
public sealed interface ProducedEquipmentOrigin extends ExactEquipmentOrigin permits ManufacturedEquipmentOrigin, StationEquipmentOrigin {
    ProductionOutputAuthority.Independent authority();
    ProductionOperation operation();
    Optional<PhysicalCustodyLease> physicalCustody();
}
