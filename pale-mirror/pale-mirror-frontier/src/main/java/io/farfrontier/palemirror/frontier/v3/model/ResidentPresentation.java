package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import java.util.Locale;

/** Read-only inspection projection. Labels never grant work, capability or execution authority. */
public record ResidentPresentation(String name, String settlement, String task, String role, String activity) {
    public static ResidentPresentation from(FrontierWorldState state, SubjectId actor) {
        var resident = FrontierWorldStateSupport.resident(state, actor);
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), resident.settlementId());
        var assignment = HumanAssignmentProjection.compile(state).assignment(actor);
        String task = switch (assignment.kind()) {
            case IDLE -> "None";
            case CLINICAL_CARE -> "Treat patient";
            case FIELD_HARVEST -> "Harvest and deliver crops";
            case EXTRACTION -> "Extract and store resources";
            case FORESTRY -> "Fell trees and store wood";
            case EQUIPMENT_SERVICE -> "Return equipment";
            case PRODUCTION -> "Production";
            case COURIER -> "Transport resources";
            case GROUP_MEMBER -> "Expedition";
            case GUARD -> io.farfrontier.palemirror.frontier.v3.model.security.GuardPresentation.task(state,assignment.ownerId().orElseThrow());
            case ROUTE_PATROL -> "Route patrol";
            case SETTLEMENT_DEFENCE -> "Settlement defence";
            case ENGINEERING_RECOVERY -> "Repair infrastructure";
            case SETTLEMENT_SERVICE -> "Facility service";
            case MEDICAL_EVACUATION -> "Treat and evacuate patient";
            case TRANSIT -> "Relocation";
        };
        String role = switch (assignment.kind()) {
            case IDLE -> "Unassigned";
            case CLINICAL_CARE -> "Medic";
            case FIELD_HARVEST -> "Farmer";
            case EXTRACTION -> "Miner";
            case FORESTRY -> "Woodcutter";
            case EQUIPMENT_SERVICE -> "Resident";
            case PRODUCTION -> assignment.ownerId().map(state.productionJobs()::get)
                    .flatMap(ProductionJob::stationWork).map(work -> switch (state.bootstrap().ruleset().production().require(work.recipeId()).capability()) {
                        case BAKING -> "Baker";
                        case SMELTING -> "Smelter";
                        case FABRICATION -> "Toolsmith";
                        case WOODWORKING -> "Carpenter";
                        case SPINNING, WEAVING -> "Weaver";
                    }).orElse("Production worker");
            case COURIER -> "Carrier";
            case GROUP_MEMBER -> "Companion";
            case GUARD -> state.strategicPlans().guards().get(assignment.ownerId().orElseThrow()).method()==io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW?"Crossbow guard":"Sword guard";
            case ROUTE_PATROL -> "Guard";
            case SETTLEMENT_DEFENCE -> words(HumanTacticalFunctionProjection.derive(state, actor).name());
            case ENGINEERING_RECOVERY -> "Engineer";
            case SETTLEMENT_SERVICE -> "Service worker";
            case MEDICAL_EVACUATION -> "Medical worker";
            case TRANSIT -> "Traveller";
        };
        var clinical=state.humanPopulation().clinical().taskFor(actor);
        if(clinical.filter(t->io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalAuthority.current(state,t)).isPresent()){
            var care=clinical.orElseThrow();role=care.role()==io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask.Role.PATIENT?"Patient":"Medic";
            task=switch(care.phase()){case SELECT->"Assess care";case SUPPLY->"Collect bandages";case APPROACH->"Go to care station";case TEND->care.patient().equals(actor)?"Self-tend":"Dress injuries";case REST->"Recover in bed";};
        }
        if (assignment.kind() == HumanAssignmentKind.MEDICAL_EVACUATION) {
            var operation = state.humanPopulation().medicalOperations().get(assignment.ownerId().orElseThrow());
            if (operation.patientId().equals(actor)) {
                task = "Receive medical care";
                role = "Patient";
            }
        }
        var groups = state.unitGroups().groups().values().stream()
                .filter(group -> group.phase() != UnitGroup.Phase.CLOSED)
                .filter(group -> group.members().stream().anyMatch(member -> member.actorId().equals(actor))).toList();
        if (groups.size() > 1) throw new IllegalStateException("resident inspection has competing group memberships");
        if (!groups.isEmpty()) {
            var group = groups.getFirst();
            task = words(group.mission().kind().name()) + " · " + words(group.phase().name());
            role = switch (group.member(actor).role()) {
                case CARRIER -> "Carrier";
                case ESCORT -> "Escort";
                case GUIDE -> "Companion";
            };
        }
        var meal = state.humanPopulation().meals().get(actor);
        String activity;
        var safety=state.combat().evasions().get(actor);
        if(safety!=null)activity=safety.execution().isEmpty()?"Preparing to escape":state.actorMovements().containsKey(actor)?"Escaping threat":"Seeking safety";
        else if (meal != null) activity = switch (meal.phase()) {
            case MOVE -> "Going for food";
            case TAKE -> "Taking food";
            case MOVE_TO_DINING -> "Going to dining area";
            case CLEAR_ACCESS -> "Leaving service point";
            case CONSUME -> "Eating";
        };
        else if (state.actorMovements().containsKey(actor)) activity = "Moving";
        else {
            var execution = state.actorExecutions().actors().get(actor);
            activity = execution == null || execution.current().isEmpty() ? "Idle"
                    : execution.current().orElseThrow().activityKind() == io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.REST ? "Sleeping"
                    : words(execution.current().orElseThrow().activityKind().name());
        }
        return new ResidentPresentation(resident.name(), home.displayName(), task, role, activity);
    }

    private static String words(String value) { return value.toLowerCase(Locale.ROOT).replace('_', ' '); }
}
