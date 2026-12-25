package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable semantic interface of an infirmary: public ingress, throat, interior connector and
 * bounded care stations.
 *
 * <p>Surfaces and body cells are intentionally different values. This lets the same compiled
 * port represent a real one-block grade between public ground and a raised building foundation,
 * without inventing a hidden horizontal lane or a second entrance at runtime.</p>
 */
public record SettlementInfirmaryTreatmentPort(SubjectId settlementId, SubjectId infirmaryId,
                                               FacilityFacing facing, SurfaceAnchor interiorSurface,
                                               SurfaceAnchor throatSurface, List<SurfaceAnchor> exteriorApproach,
                                               SurfaceAnchor patientSurface,
                                               List<SurfaceAnchor> medicSurfaces) {
    public SettlementInfirmaryTreatmentPort {
        Objects.requireNonNull(settlementId, "infirmary port settlement");
        Objects.requireNonNull(infirmaryId, "infirmary port id");
        Objects.requireNonNull(facing, "infirmary port facing");
        Objects.requireNonNull(interiorSurface, "infirmary port interior");
        Objects.requireNonNull(throatSurface, "infirmary port throat");
        exteriorApproach = List.copyOf(Objects.requireNonNull(exteriorApproach, "infirmary port approach"));
        if (exteriorApproach.isEmpty()) throw new IllegalArgumentException("infirmary approach is empty");
        Objects.requireNonNull(patientSurface, "infirmary patient surface");
        medicSurfaces = List.copyOf(Objects.requireNonNull(medicSurfaces, "infirmary medic surfaces"));
        if (medicSurfaces.size() != 2 || !adjacent(interiorSurface, throatSurface) || !adjacent(throatSurface, exteriorApproach.getLast())) {
            throw new IllegalArgumentException("infirmary port must retain one entrance and two medic stations");
        }
        if (medicSurfaces.stream().anyMatch(surface -> surface.y() != patientSurface.y()) || medicSurfaces.contains(patientSurface)) {
            throw new IllegalArgumentException("infirmary treatment formation must use distinct same-level surfaces");
        }
        new TraversalPath(composeArrival(exteriorApproach, throatSurface, interiorSurface));
    }

    /**
     * The structure plan owns its facing. A terrain/provider compiler can therefore supply a
     * different orientation without asking a HOT executor to infer an entrance from a centre.
     */
    public static SettlementInfirmaryTreatmentPort forInfirmary(SettlementStructure infirmary) {
        Objects.requireNonNull(infirmary, "settlement infirmary");
        if (infirmary.kind() != StructureKind.INFIRMARY) throw new IllegalArgumentException("only an infirmary owns a treatment port");
        if(infirmary.definition().representation()==io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED) {
            var layout=io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(infirmary);var port=layout.primaryEntrance();
            return new SettlementInfirmaryTreatmentPort(infirmary.settlementId(),infirmary.id(),infirmary.facing(),port.interiorConnector(),port.thresholdSurface(),
                    port.exteriorApproach(),layout.placement().support(layout.definition().anchor("patient")),
                    java.util.stream.Stream.of("medic_left","medic_right").map(key->layout.placement().support(layout.definition().anchor(key))).toList());
        }
        FacilityFacing facing = infirmary.facing();
        SurfaceAnchor center = new SurfaceAnchor(infirmary.anchor());
        SurfaceAnchor interior = facing.step(center, 2);
        SurfaceAnchor throat = facing.step(center, 3);
        SurfaceAnchor approach = facing.step(center, 4);
        // The flat graybox provider must not claim a lower datum inside its immutable neutral
        // foundation: materialization is intentionally air-only and cannot excavate that base.
        // A surveyed terrain provider supplies a genuine grade as part of its own topology.
        SurfaceAnchor exterior = facing.step(approach, 2);
        SurfaceAnchor patient = facing.step(center, 1);
        return new SettlementInfirmaryTreatmentPort(infirmary.settlementId(), infirmary.id(), facing, interior, throat, List.of(exterior, facing.step(approach, 1), approach),
                patient, List.of(facing.stepLeft(interior, 1), facing.stepRight(interior, 1)));
    }

    /** Two body cells absent from the wall/roof projection above the throat. */
    public List<BlockPosition> throatAirCells() { return List.of(throatSurface.support().offset(0, 1, 0), throatSurface.support().offset(0, 2, 0)); }

    /** Structure-owned access support; exterior street ground remains unowned. */
    public List<SurfaceAnchor> ownedAccessSurfaces() {
        return exteriorApproach.subList(1, exteriorApproach.size());
    }

    /** All ingress nodes, from naturally observed street support to internal connector. */
    public List<SurfaceAnchor> arrivalSurfaces() {
        return composeArrival(exteriorApproach, throatSurface, interiorSurface);
    }

    public TraversalPath arrivalPath() { return new TraversalPath(arrivalSurfaces()); }
    public FacilityTraversalPort topologyPort() {
        return new FacilityTraversalPort(infirmaryId, facing, exteriorApproach, throatSurface,
                interiorSurface, List.of(patientSurface, medicSurfaces.getFirst(), medicSurfaces.getLast()), List.of(),
                java.util.Set.of(TraversalCapability.PEDESTRIAN));
    }
    public SurfaceAnchor approachSurface() { return exteriorApproach.getLast(); }
    public SurfaceAnchor exteriorApproachSurface() { return exteriorApproach.getFirst(); }
    public List<SurfaceAnchor> ingressSurfaces() { return List.of(approachSurface(), throatSurface, interiorSurface); }

    /** A clinical team must fit actual planned stations before admission, not after body dispatch. */
    public void requireMedicCapacity(int count) {
        if (count < 1 || count > medicSurfaces.size())
            throw new IllegalArgumentException("medical team exceeds the infirmary's declared treatment capacity");
    }

    /** Patient first, then the bounded ordered medical-team positions. */
    public SurfaceAnchor treatmentSurface(int ordinal) {
        return switch (ordinal) {
            case 0 -> patientSurface;
            case 1, 2 -> medicSurfaces.get(ordinal - 1);
            default -> throw new IllegalArgumentException("medical scene exceeds bounded treatment formation");
        };
    }

    private static boolean adjacent(SurfaceAnchor first, SurfaceAnchor second) {
        return Math.abs(first.x() - second.x()) + Math.abs(first.z() - second.z()) == 1 && Math.abs(first.y() - second.y()) <= 1;
    }

    private static List<SurfaceAnchor> composeArrival(List<SurfaceAnchor> approach,
                                                       SurfaceAnchor throat, SurfaceAnchor interior) {
        List<SurfaceAnchor> values = new ArrayList<>(approach);
        values.add(throat); values.add(interior);
        return List.copyOf(values);
    }
}
