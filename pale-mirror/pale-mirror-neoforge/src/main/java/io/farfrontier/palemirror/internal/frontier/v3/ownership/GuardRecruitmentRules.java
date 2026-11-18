package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.GuardEquipment;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieServices;
import org.kie.api.runtime.KieSessionsPool;

/** Security considers an economic offer against its own roster and the world's declared tool policy. */
public final class GuardRecruitmentRules implements AutoCloseable {
    public record Home(CanonicalOwnerId owner, GuardRecruitmentState.Policy policy, long offerSequence, long operationSequence, int count, long ranged) { }
    public record Occupied(SubjectId duty, SubjectId resident, SubjectId item) { }
    public record ToolPolicy(ToolCatalog catalog) { }
    public record Waiting() { }
    public record Admitted(GuardRecruitmentOffer offer) { }
    public record VisitHome(CanonicalOwnerId owner, long operationSequence, long revision) { }
    public record VisitAdmitted(GuardEquipmentVisit visit) { }
    public enum RecallPurpose { RETURN_ISSUED, RELEASE_UNISSUED }
    public record RecallInput(GuardRecruitmentState home, SettlementEconomyState policy, GuardRecruitmentState.Appointment appointment,
            java.util.Optional<ExactEquipmentState> item) { }
    public record RecallAdmitted(RecallPurpose purpose) { }
    private record GroupPatrolAdmitted(GuardGroupPatrolPermission input) { }
    private record PatrolAdmitted(GuardPatrolPermission input) { }
    private record InterceptAdmitted(GuardInterceptPermission input) { }
    private record InvestigationAdmitted(GuardInvestigationPermission input) { }
    private record ColdResponseAdmitted(GuardColdResponsePermission input) { }
    private record ResponseReviewAdmitted(GuardResponseReviewPermission input) { }
    private record SupplyAdmitted(GuardSupplyPermission input) { }
    private final KieSessionsPool pool;
    public GuardRecruitmentRules(int workers) {
        if (workers < 1 || workers > 16) throw new IllegalArgumentException("guard rule worker bound");
        var home = DSL.declarationOf(Home.class, "home"); var occupied = DSL.declarationOf(Occupied.class, "occupied");
        var tools = DSL.declarationOf(ToolPolicy.class, "tools"); var waiting = DSL.declarationOf(Waiting.class, "waiting");
        var offer = DSL.declarationOf(GuardRecruitmentOffer.class, "offer");
        var supply = DSL.declarationOf(GuardSupplyPermission.class,"supply");
        var visitHome = DSL.declarationOf(VisitHome.class, "visitHome");
        var appointment = DSL.declarationOf(GuardRecruitmentState.Appointment.class, "appointment");
        var visit = DSL.declarationOf(GuardEquipmentVisit.class, "visit");
        var recall = DSL.declarationOf(RecallInput.class, "recall"); var purpose = DSL.declarationOf(RecallPurpose.class, "recallPurpose");
        var groupPatrol = DSL.declarationOf(GuardGroupPatrolPermission.class, "groupPatrol");
        var patrol = DSL.declarationOf(GuardPatrolPermission.class, "patrol");
        var intercept = DSL.declarationOf(GuardInterceptPermission.class, "intercept");
        var investigation = DSL.declarationOf(GuardInvestigationPermission.class, "investigation");
        var responseReview = DSL.declarationOf(GuardResponseReviewPermission.class, "responseReview");
        var coldResponse = DSL.declarationOf(GuardColdResponsePermission.class, "coldResponse");
        var model = new ModelImpl().addRule(PatternDSL.rule("exact security group route and observed formation progress").build(
                PatternDSL.pattern(groupPatrol).expr("current issued cohort and retained inspection predecessor", GuardGroupPatrolPermission::permits),
                DSL.on(groupPatrol).execute((drools, input) -> drools.logicalInsert(new GroupPatrolAdmitted(input))))).addRule(PatternDSL.rule("exact intercept target pose and current role-owned station").build(
                PatternDSL.pattern(intercept).expr("relevant target grant and current goal", GuardInterceptPermission::permits),
                DSL.on(intercept).execute((drools, input) -> drools.logicalInsert(new InterceptAdmitted(input))))).addRule(PatternDSL.rule("exact vacant body and issued role may approach an assigned sighting").build(
                PatternDSL.pattern(coldResponse).expr("current custody, role, loan and assigned contact", GuardColdResponsePermission::permits),
                DSL.on(coldResponse).execute((drools, input) -> drools.logicalInsert(new ColdResponseAdmitted(input))))).addRule(PatternDSL.rule("dated dispatch with current local participants and knowledge").build(
                PatternDSL.pattern(responseReview).expr("current role, life, incarnation, loan and local knowledge", GuardResponseReviewPermission::permits),
                DSL.on(responseReview).execute((drools, input) -> drools.logicalInsert(new ResponseReviewAdmitted(input))))).addRule(PatternDSL.rule("exact last-seen search and observed pause progression").build(
                PatternDSL.pattern(investigation).expr("current role, sighting and arrival", GuardInvestigationPermission::permits),
                DSL.on(investigation).execute((drools, input) -> drools.logicalInsert(new InvestigationAdmitted(input))))).addRule(PatternDSL.rule("exact peaceful coverage progression and observed watch arrival").build(
                PatternDSL.pattern(patrol).expr("current role, declared target or completed arrival", GuardPatrolPermission::permits),
                DSL.on(patrol).execute((drools, input) -> drools.logicalInsert(new PatrolAdmitted(input))))).addRule(PatternDSL.rule("funded guard offer has a vacant resident/item and method slot").build(
                PatternDSL.pattern(home), PatternDSL.pattern(tools), DSL.not(PatternDSL.pattern(waiting)),
                PatternDSL.pattern(offer)
                        .expr("exact home and unused economic offer", home, (proposal, state) -> proposal.target().equals(state.owner())
                                && proposal.operation().sequence() > state.offerSequence() && state.operationSequence() <= Long.MAX_VALUE - (proposal.stockOwner().isPresent()?4:3)
                                && proposal.expectedGeneration() < Long.MAX_VALUE)
                        .expr("funded method vacancy", home, (proposal, state) -> {
                            int target = Math.min(state.policy().staffingLimit(), proposal.desiredStaffing()); int ranged = state.policy().rangedTarget(target);
                            return state.count() < target && (proposal.method() == CombatMethod.CROSSBOW ? state.ranged() < ranged
                                    : state.count() - state.ranged() < target - ranged);
                        })
                        .expr("serviceable declared weapon capability", tools, (proposal, policy) ->
                                GuardEquipment.requirements(proposal.method()).serviceable(policy.catalog(), proposal.item())),
                DSL.not(PatternDSL.pattern(occupied).expr("no duplicate appointment participant", offer, (existing, proposal) ->
                        existing.duty().equals(proposal.duty()) || existing.resident().equals(proposal.residentAuthority().subject()) || existing.item().equals(proposal.item().id()))),
                DSL.on(offer).execute((drools, proposal) -> drools.logicalInsert(new Admitted(proposal)))))
                .addRule(PatternDSL.rule("guard owns one retained equipment visit under its exact loan").build(
                        PatternDSL.pattern(visitHome).expr("sequence capacity", state -> state.operationSequence() < Long.MAX_VALUE && state.revision() < Long.MAX_VALUE),
                        PatternDSL.pattern(appointment).expr("no pending equipment transfer", value -> value.equipmentTransfer().isEmpty() && value.retirement().isEmpty() && value.storedDeath().isEmpty() && value.storedRecall().isEmpty()),
                        PatternDSL.pattern(visit).expr("exact declared security owner", visitHome, (request, state) -> request.target().equals(state.owner())
                                        && state.operationSequence() <= Long.MAX_VALUE - (request.kind() == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.EQUIPMENT_RETURN ? 3 : 1))
                                .expr("current appointment and loan", appointment, (request, value) -> request.duty().equals(value.duty().id())
                                        && request.dutyRevision() == value.duty().revision() && request.equipmentOwner().equals(value.equipmentOwner())
                                        && request.reservation().equals(value.reservation()) && request.expectedItem().id().equals(value.duty().weapon())
                                        && request.actuation().execution().equals(value.duty().execution()))
                                .expr("phase permits this explicit equipment purpose", appointment, (request, value) ->
                                        request.kind() == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.EQUIPMENT_ISSUE
                                            ? value.duty().phase() == io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.EQUIPPING && request.endpoint().equals(value.duty().source())
                                            : value.duty().phase() == io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.ON_DUTY
                                                || value.duty().phase() == io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.RETURNING),
                        DSL.on(visit).execute((drools, request) -> drools.logicalInsert(new VisitAdmitted(request)))))
                .addRule(PatternDSL.rule("current economic need recalls a peaceful exact guard role").build(
                        PatternDSL.pattern(tools),
                        PatternDSL.pattern(recall)
                                .expr("bounded successor revisions", input -> input.home().revision() < Long.MAX_VALUE && input.appointment().duty().revision() < Long.MAX_VALUE)
                                .expr("exact economic sponsor and admitted offer lineage", input -> input.policy().owner().equals(new CanonicalOwnerId(
                                        input.home().owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, input.home().owner().subject()))
                                        && input.policy().offerSequence() >= input.home().acceptedOfferSequence())
                                .expr("current peaceful appointment without a competing release", input -> {
                                    var value = input.appointment(); return value.equals(input.home().appointments().get(value.duty().id()))
                                            && value.equipmentTransfer().isEmpty() && value.retirement().isEmpty() && value.storedDeath().isEmpty() && value.storedRecall().isEmpty()
                                            && input.home().security().response(value.duty().id()).isEmpty();
                                })
                                .expr("staffing, settled unserviceable weapon or rejected unissued stock access", tools, (input, catalog) -> maintenanceRequired(input.appointment(), input.item(), catalog.catalog())
                                        || input.appointment().stock().filter(stock->stock.phase()==GuardStockService.Phase.REFUSED).isPresent()
                                        || input.item().filter(ExactEquipmentState::storedSourceLost).isPresent()
                                        || io.farfrontier.palemirror.frontier.v3.model.GuardStaffingRelease.requested(
                                        input.policy().permissions(), input.home().appointments().values().stream().map(GuardRecruitmentState.Appointment::duty)
                                            .sorted(java.util.Comparator.comparing(io.farfrontier.palemirror.frontier.v3.model.GuardDuty::id)).toList(),
                                        Math.min(input.home().policy().staffingLimit(), input.policy().guardTarget()), input.appointment().duty())),
                        PatternDSL.pattern(purpose).expr("explicit issued versus positively stored release", recall, (selected, input) -> {
                            var phase = input.appointment().duty().phase();
                            return switch (selected) {
                                case RETURN_ISSUED -> (phase == io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.ON_DUTY || phase == io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.RESUPPLYING)
                                        && input.home().lastOperationSequence() <= Long.MAX_VALUE - 3;
                                case RELEASE_UNISSUED -> phase == io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.EQUIPPING
                                        && input.home().lastOperationSequence() <= Long.MAX_VALUE - 2 && input.item().filter(item ->
                                            !item.retired() && item.owner().equals(input.appointment().equipmentOwner()) && item.transfer().isEmpty() && !item.combatPending()
                                            && item.death().pending().isEmpty() && (item.item().custody() instanceof io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.ContainerSlot || item.storedSourceLost())
                                            && item.reservation().filter(loan -> loan.operation().equals(input.appointment().reservation())).isPresent()).isPresent();
                            };
                        }), DSL.on(purpose).execute((drools, selected) -> drools.logicalInsert(new RecallAdmitted(selected)))));
        model.addRule(PatternDSL.rule("current guard obtains owned ammunition at a declared warehouse").build(
                PatternDSL.pattern(supply)
                    .expr("current idle crossbow appointment",input->{
                        var current=input.appointment();return current!=null && current.duty().method()==CombatMethod.CROSSBOW
                            && input.selected().supply().execution().equals(current.duty().execution()) && input.selected().supply().economicOwner().equals(input.home().owner().subject())
                            && current.duty().phase()==io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.ON_DUTY
                            && current.duty().revision()==input.selected().dutyRevision() && current.stock().filter(value->value.phase()==GuardStockService.Phase.ACTIVE && value.supply().isEmpty()).isPresent()
                            && current.equipmentTransfer().isEmpty() && current.retirement().isEmpty() && current.storedDeath().isEmpty() && current.storedRecall().isEmpty();})
                    .expr("exact current role and held weapon",input->{
                        var current=input.appointment();var body=input.body();var item=input.weapon();
                        return current!=null && body.world().equals(input.home().owner().world()) && body.actorId().equals(current.duty().execution().actorId())
                            && body.executionAdmitted() && body.execution().equals(java.util.Optional.of(current.duty().execution()))
                            && body.location().condition().status()==io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.ALIVE
                            && !item.retired() && item.owner().equals(current.equipmentOwner())
                            && item.item().custody().equals(new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.Actor(body.actorId()))
                            && item.reservation().filter(loan->loan.operation().equals(current.reservation()) && ExactEquipmentState.borrowerMatches(loan,current.duty().execution())).isPresent()
                            && item.transfer().isEmpty() && !item.combatPending() && item.death().pending().isEmpty();})
                    .expr("resource-side access still granted",input->{var current=input.appointment();if(current==null || current.stock().isEmpty())return false;var access=current.stock().orElseThrow().access();
                        return input.stock().owner().equals(access.target()) && access.equals(input.stock().access().get(access.client())) && !input.stock().pending().containsKey(access.client());})
                    .expr("bounded exact source and unclaimed owned stock",input->input.sourceDeclared() && input.ownedStockAvailable())
                    .expr("actual ammunition need and free declared pocket",GuardSupplyPermission::emptyPocketAndNeed),
                DSL.on(supply).execute((drools,input)->drools.logicalInsert(new SupplyAdmitted(input)))));
        var config = KieServices.Factory.get().newKieBaseConfiguration(null, GuardRecruitmentRules.class.getClassLoader());
        pool = KieBaseBuilder.createKieBaseFromModel(model, config).newKieSessionsPool(workers);
    }
    public boolean admits(GuardRecruitmentState state, ToolCatalog tools, GuardRecruitmentOffer offer) {
        var session = pool.newKieSession();
        try {
            session.insert(new Home(state.owner(), state.policy(), state.acceptedOfferSequence(), state.lastOperationSequence(), state.appointments().size(),
                    state.appointments().values().stream().filter(appointment -> appointment.duty().method() == CombatMethod.CROSSBOW).count()));
            session.insert(new ToolPolicy(tools)); state.pending().ifPresent(ignored -> session.insert(new Waiting()));
            state.appointments().values().forEach(appointment -> session.insert(new Occupied(appointment.duty().id(), appointment.duty().execution().actorId(), appointment.duty().weapon())));
            session.insert(offer);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard recruitment rule activation bound exceeded");
            return session.getObjects(Admitted.class::isInstance).stream().map(Admitted.class::cast).anyMatch(result -> result.offer().equals(offer));
        } finally { session.dispose(); }
    }
    public boolean admits(GuardRecruitmentState state, GuardEquipmentVisit visit) {
        var session = pool.newKieSession();
        try {
            session.insert(new VisitHome(state.owner(), state.lastOperationSequence(), state.revision()));
            var appointment = state.appointments().get(visit.duty());
            if (appointment != null) session.insert(appointment);
            session.insert(visit);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard equipment rule activation bound exceeded");
            return session.getObjects(VisitAdmitted.class::isInstance).stream().map(VisitAdmitted.class::cast).anyMatch(value -> value.visit().equals(visit));
        } finally { session.dispose(); }
    }
    public static boolean maintenanceRequired(GuardRecruitmentState.Appointment appointment, java.util.Optional<ExactEquipmentState> item, ToolCatalog tools) {
        return appointment.duty().phase() != io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.RETURNING
                && item.filter(value -> !value.retired() && !value.nativePending() && value.owner().equals(appointment.equipmentOwner())
                    && value.reservation().filter(loan -> loan.operation().equals(appointment.reservation())
                        && ExactEquipmentState.borrowerMatches(loan, appointment.duty().execution())).isPresent()
                    && !GuardEquipment.requirements(appointment.duty().method()).serviceable(tools, value.item())).isPresent();
    }
    public java.util.Optional<RecallPurpose> recall(RecallInput input, ToolCatalog tools) {
        var session = pool.newKieSession();
        try {
            session.insert(input); session.insert(new ToolPolicy(tools)); session.insert(RecallPurpose.RETURN_ISSUED); session.insert(RecallPurpose.RELEASE_UNISSUED);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard recall activation bound exceeded");
            var admitted = session.getObjects(RecallAdmitted.class::isInstance).stream().map(RecallAdmitted.class::cast).toList();
            if (admitted.size() > 1) throw new IllegalStateException("guard recall has competing physical purposes");
            return admitted.stream().map(RecallAdmitted::purpose).findFirst();
        } finally { session.dispose(); }
    }
    public boolean admitsGroupPatrol(GuardGroupPatrolPermission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("group patrol activation bound exceeded");
            return session.getObjects(GroupPatrolAdmitted.class::isInstance).stream().map(GroupPatrolAdmitted.class::cast).anyMatch(value -> value.input().equals(input));
        } finally { session.dispose(); }
    }
    public boolean admitsPatrol(GuardPatrolPermission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard patrol activation bound exceeded");
            return session.getObjects(PatrolAdmitted.class::isInstance).stream().map(PatrolAdmitted.class::cast).anyMatch(value -> value.input().equals(input));
        } finally { session.dispose(); }
    }
    public boolean admitsIntercept(GuardInterceptPermission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input); session.fireAllRules(2);
            return session.getObjects(value -> value instanceof InterceptAdmitted admitted && admitted.input().equals(input)).size() == 1;
        } finally { session.dispose(); }
    }
    public boolean admitsInvestigation(GuardInvestigationPermission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard search activation bound exceeded");
            return session.getObjects(InvestigationAdmitted.class::isInstance).stream().map(InvestigationAdmitted.class::cast).anyMatch(value -> value.input().equals(input));
        } finally { session.dispose(); }
    }
    public boolean admitsResponseReview(GuardResponseReviewPermission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("security response review activation bound exceeded");
            return session.getObjects(ResponseReviewAdmitted.class::isInstance).stream().map(ResponseReviewAdmitted.class::cast).anyMatch(value -> value.input().equals(input));
        } finally { session.dispose(); }
    }
    public boolean admitsColdResponse(GuardColdResponsePermission input) {
        var session = pool.newKieSession();
        try {
            session.insert(input);
            if (session.fireAllRules(4) == 4) throw new IllegalStateException("guard COLD approach activation bound exceeded");
            return session.getObjects(ColdResponseAdmitted.class::isInstance).stream().map(ColdResponseAdmitted.class::cast).anyMatch(value -> value.input().equals(input));
        } finally { session.dispose(); }
    }
    public boolean admitsSupply(GuardSupplyPermission input) {
        var session=pool.newKieSession();
        try {session.insert(input);session.fireAllRules();return !session.getObjects(value->value instanceof SupplyAdmitted admitted && admitted.input().equals(input)).isEmpty();}
        finally{session.dispose();}
    }
    @Override public void close() { pool.shutdown(); }
}
