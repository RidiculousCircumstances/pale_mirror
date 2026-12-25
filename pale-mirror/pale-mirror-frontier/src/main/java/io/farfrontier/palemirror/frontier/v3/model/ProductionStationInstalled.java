package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.*;

/** An ordinary placed machine is a new instance with an explicitly supplied facility/capability relation. */
public record ProductionStationInstalled(ContainerRecord container, BlockPosition position, List<FixedContainerAdoption.PlacedResource> contents,
        ProductionOutputAuthority outputAuthority) implements FrontierPayload {
    public static final String TYPE = "frontier.production_station_installed";
    public ProductionStationInstalled(ContainerRecord container,BlockPosition position,List<FixedContainerAdoption.PlacedResource> contents) {
        this(container,position,contents,new ProductionOutputAuthority.KernelInventory());
    }
    public ProductionStationInstalled {
        Objects.requireNonNull(container); Objects.requireNonNull(position);Objects.requireNonNull(outputAuthority); contents = List.copyOf(contents);
        if (container.productionStation().isEmpty() || container.purpose() != ContainerPurpose.PRODUCTION_STATION
                || container.slotCount() != container.productionStation().orElseThrow().inventorySize())
            throw new IllegalArgumentException("machine installation lacks its complete instance declaration");
    }
    @Override public String type() { return TYPE; }
    @Override public boolean requiresDurableBeforeEffect() { return true; }
    public FrontierWorldState apply(FrontierWorldState state, SubjectId subject,
            java.util.function.BiFunction<FrontierWorldState, ProductionStationSpec, FrontierWorldStateUpdate> installationPort) {
        var spec = container.productionStation().orElseThrow();
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), container.ownerId());
        var facility = home.structures().stream().filter(value -> value.id().equals(spec.facilityId())).findFirst().orElseThrow(
                () -> new IllegalArgumentException("installed machine has no declared owning facility"));
        var supported = SettlementStructureFootprint.supportSurfaces(facility);
        ProductionPlaces.require(spec.capability(), facility);
        var declared = ProductionFacilityLayout.station(facility, spec.workplaceId());
        if (declared.capability() != spec.capability() || !declared.inputSlots().equals(spec.inputSlots())
                || declared.outputSlot() != spec.outputSlot() || !declared.fuelSlot().equals(spec.fuelSlot())
                || !declared.maintenanceSlot().equals(spec.maintenanceSlot()) || !declared.equipmentType().equals(spec.equipmentType()) || !declared.facing().equals(spec.facing())
                || !declared.socketSurface().equals(spec.socketSurface()) || !declared.workerStation().equals(spec.workerStation()))
            throw new IllegalArgumentException("installed machine differs from the declared equipment mount");
        if (!subject.equals(spec.id()) || state.productionStations().machines().containsKey(subject)
                || !state.bootstrap().bounds().contains(position) || !position.equals(spec.socketSurface().support().offset(0, 1, 0))
                || !FacilityFunctionAvailability.mayUse(state, facility.id())
                || !supported.contains(spec.socketSurface()) || !supported.contains(spec.workerStation())
                || !state.bootstrap().ruleset().production().requireEquipment(spec.equipmentType()).capabilities().contains(spec.capability())
                || state.inventory().containers().values().stream().flatMap(record -> record.productionStation().stream())
                    .anyMatch(prior -> prior.id().equals(spec.id()) || prior.facilityId().equals(spec.facilityId()) && prior.workplaceId().equals(spec.workplaceId())
                        && state.inventory().surfaces().get(prior.containerId()).status() != ContainerSurfaceStatus.RETIRED))
            throw new IllegalArgumentException("machine installation has foreign instance/facility/socket or competing equipment");
        for (var value : contents) {
            var section = container.compartmentLayout().sectionAt(value.slot());
            if (!ProductionStationRecipe.accepts(state.bootstrap().ruleset().production(), spec, section, value.lot().itemKind()))
                throw new IllegalArgumentException("installed material is not admitted by its declared compartment");
        }
        if(outputAuthority instanceof ProductionOutputAuthority.Independent independent
                && (!independent.world().owner().world().equals(state.bootstrap().worldId()) || !independent.producer().subject().equals(subject)))
            throw new IllegalArgumentException("installed station output has another registered production owner");
        var machine=ProductionStations.Machine.installed(subject);
        if(outputAuthority instanceof ProductionOutputAuthority.Independent independent)machine=machine.assignOutput(independent);
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(FixedContainerAdoption.adoptPlaced(state.inventory(), container, position, contents))
                .fencedRecovery(FixedContainerAdoption.prepare(state.fencedRecovery(), container))
                .productionStations(state.productionStations().with(machine))
                .merge(installationPort.apply(state, spec)));
    }
}
