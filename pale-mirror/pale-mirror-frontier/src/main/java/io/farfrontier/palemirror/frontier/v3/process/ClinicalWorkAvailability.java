package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import java.util.*;

/** The clinical owner retains exactly the patient/refusal facts used by its work port. */
final class ClinicalWorkAvailability {
    private static final ImmutableGroupView<SubjectId, ClinicalTask, SubjectId> PATIENTS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, ClinicalTask, SubjectId> MEDICS = new ImmutableGroupView<>();
    private record Patient(SubjectId task, SubjectId patient, boolean needsDressing, boolean medicAssigned) { }
    private record Inputs(boolean ownCare, List<Patient> patients) {
        static Inputs capture(FrontierWorldState state, ResidentProfile resident) {
            boolean ownCare = ClinicalAuthority.needsCare(state, resident.id());
            if (ownCare) return new Inputs(true, List.of());
            var clinical = state.humanPopulation().clinical();
            var local = PATIENTS.unorderedRows(state.bootstrap(), clinical.tasks(),
                    task -> task.role() == ClinicalTask.Role.PATIENT ? Set.of(task.home()) : Set.of(), resident.settlementId());
            var quality = state.bootstrap().ruleset().clinical().quality(resident.skill(ResidentSkill.MEDICINE), false);
            var patients = local.stream().filter(task -> !task.actor().equals(resident.id()))
                    .sorted(Comparator.comparing(ClinicalTask::id)).map(task -> {
                        var wound = clinical.wounds().get(task.patient());
                        var medics = MEDICS.unorderedRows(state.bootstrap(), clinical.tasks(),
                                other -> other.role() == ClinicalTask.Role.MEDIC ? Set.of(other.patient()) : Set.of(), task.patient());
                        return new Patient(task.id(), task.patient(), wound != null && wound.needsDressing(quality), !medics.isEmpty());
                    }).toList();
            return new Inputs(false, patients);
        }
        boolean available() { return !ownCare && patients.stream().anyMatch(patient -> patient.needsDressing() && !patient.medicAssigned()); }
    }
    static boolean available(FrontierWorldState state, ResidentProfile resident) { return Inputs.capture(state, resident).available(); }
    static ResidentWorkAvailabilityPort.Read read(FrontierWorldState state, ResidentProfile resident, long atTick) {
        var inputs = Inputs.capture(state, resident);
        return new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.MEDICAL, atTick,
                inputs.available(), java.util.Optional.empty(), (current, now) -> inputs.equals(Inputs.capture(current, resident)));
    }
    /** A task's event subject is its task ID, not the settlement whose work
     * preference changed. Publish that existing local wake address explicitly. */
    static Set<SubjectId> wakeKeys(FrontierWorldState before, FrontierWorldState after) {
        var keys = new HashSet<SubjectId>();
        var previous = before.humanPopulation().clinical(); var current = after.humanPopulation().clinical();
        ImmutableMapChanges.forEach(previous.tasks(), current.tasks(), change -> {
            var left = change.before(); var right = change.after();
            if (left != null && right != null && left.home().equals(right.home()) && left.patient().equals(right.patient())
                    && left.role() == right.role() && left.actor().equals(right.actor())) return;
            if (left != null) keys.add(left.home());
            if (right != null) keys.add(right.home());
        });
        ImmutableMapChanges.forEach(previous.wounds(), current.wounds(), change -> {
            var resident = after.humanPopulation().resident(change.key());
            if (resident == null) resident = before.humanPopulation().resident(change.key());
            if (resident != null) keys.add(resident.settlementId());
        });
        return Set.copyOf(keys);
    }
    private ClinicalWorkAvailability() { }
}
