package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Set;
import org.drools.model.DSL;
import org.drools.model.PatternDSL;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.kie.api.KieServices;
import org.kie.api.runtime.KieSessionsPool;

/** Local resource facts decide whether one exact reservation may change. No route or worker selection occurs here. */
public final class ExactEquipmentRules implements AutoCloseable {
    public record Equipment(CanonicalOwnerId owner, ExactItemStack item, long revision) { }
    public record Producer(CanonicalOwnerId owner, long lastAccepted, Set<ActorActivityKind> uses) { }
    public record Claim(ExactEquipmentChange.Reserve reservation) { }
    public record Basis(ExactEquipmentChange change) { }
    public record Admitted(ExactEquipmentChange change) { }
    private final KieSessionsPool pool;
    public ExactEquipmentRules(int workers) {
        if (workers < 1 || workers > 16) throw new IllegalArgumentException("equipment rule worker bound");
        var equipment = DSL.declarationOf(Equipment.class, "equipment"); var producer = DSL.declarationOf(Producer.class, "producer");
        var claim = DSL.declarationOf(Claim.class, "claim"); var change = DSL.declarationOf(ExactEquipmentChange.class, "change");
        var reserve = DSL.declarationOf(ExactEquipmentChange.Reserve.class, "reserve");
        var release = DSL.declarationOf(ExactEquipmentChange.Release.class, "release"); var basis = DSL.declarationOf(Basis.class, "basis");
        var pending = DSL.declarationOf(ExactEquipmentState.PendingTransfer.class, "pending");
        var transfer = DSL.declarationOf(ExactEquipmentChange.TransferRequest.class, "transfer");
        var unused = DSL.declarationOf(ExactEquipmentChange.Unattempted.class, "unattempted");
        var observed = DSL.declarationOf(ExactEquipmentChange.Observed.class, "observed");
        var closed = DSL.declarationOf(ExactEquipmentChange.Closed.class, "closed");
        var useState = DSL.declarationOf(MeleeEquipmentUse.State.class, "melee-use-state");
        var usePending = DSL.declarationOf(MeleeEquipmentUse.Pending.class, "melee-use-pending");
        var use = DSL.declarationOf(MeleeEquipmentUse.Prepared.class, "melee-use");
        var useObserved = DSL.declarationOf(MeleeEquipmentUse.Observed.class, "melee-use-observed");
        var useClosed = DSL.declarationOf(MeleeEquipmentUse.Closed.class, "melee-use-closed");
        var deathPending = DSL.declarationOf(EquipmentDeath.Pending.class, "equipment-death-pending");
        var death = DSL.declarationOf(EquipmentDeath.Prepared.class, "equipment-death");
        var deathObserved = DSL.declarationOf(EquipmentDeath.Observed.class, "equipment-death-observed");
        var deathClosed = DSL.declarationOf(EquipmentDeath.Closed.class, "equipment-death-closed");
        var fullState = DSL.declarationOf(ExactEquipmentState.class, "exact-equipment-state");
        var ranged = DSL.declarationOf(RangedEquipmentUse.Prepared.class, "ranged-use");
        var rangedPending = DSL.declarationOf(RangedEquipmentUse.Pending.class, "ranged-pending");
        var rangedObserved = DSL.declarationOf(RangedEquipmentUse.Observed.class, "ranged-observed");
        var rangedClosed = DSL.declarationOf(RangedEquipmentUse.Closed.class, "ranged-closed");
        var pickup=DSL.declarationOf(EquipmentGroundPickup.Prepared.class,"ground-pickup");
        var pickupObserved=DSL.declarationOf(EquipmentGroundPickup.Observed.class,"ground-pickup-observed");
        var pickupClosed=DSL.declarationOf(EquipmentGroundPickup.Closed.class,"ground-pickup-closed");
        var work = DSL.declarationOf(ExactEquipmentChange.WorkUsed.class, "completed-work-use");
        var cold = DSL.declarationOf(ColdEquipmentUse.Prepared.class, "cold-item-use");
        var maintenance = DSL.declarationOf(EquipmentMaintenance.Prepared.class, "maintenance-target");
        var repaired = DSL.declarationOf(EquipmentMaintenance.Applied.class, "maintenance-applied");
        var cancelledRepair = DSL.declarationOf(EquipmentMaintenance.Cancelled.class, "maintenance-cancelled");
        var model = new ModelImpl()
                .addRule(PatternDSL.rule("repair retains only its current exact target and loan").build(
                        PatternDSL.pattern(fullState), PatternDSL.pattern(maintenance).expr("current repair predecessor", fullState, (request, state) -> request.current(state)),
                        DSL.on(maintenance).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("repair adopts only its retained transformed result").build(
                        PatternDSL.pattern(fullState), PatternDSL.pattern(repaired).expr("same retained repair", fullState, (request, state) -> EquipmentMaintenance.currentOutcome(state, request)),
                        DSL.on(repaired).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("repair cancels only its retained positive unused result").build(
                        PatternDSL.pattern(fullState), PatternDSL.pattern(cancelledRepair).expr("same cancelled repair", fullState, (request, state) -> EquipmentMaintenance.currentOutcome(state, request)),
                        DSL.on(cancelledRepair).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("completed work changes only its exact held tool and retained loan").build(
                        PatternDSL.pattern(fullState), PatternDSL.pattern(work).expr("same admitted completed work", fullState, (request, state) -> request.current(state)),
                        DSL.on(work).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("COLD exact transfer requires its current owner and positive body/source proof").build(
                        PatternDSL.pattern(fullState), PatternDSL.pattern(cold).expr("current exact COLD predecessor", fullState, (request, state) -> request.current(state)),
                        DSL.on(cold).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("declared local equipment operation").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE),
                        PatternDSL.pattern(producer), PatternDSL.pattern(change)
                                .expr("exact item owner", equipment, (request, item) -> request.target().equals(item.owner()))
                                .expr("unused declared producer operation", producer, (request, sender) -> request.operation().producer().equals(sender.owner())
                                        && request.operation().sequence() > sender.lastAccepted()),
                        DSL.on(change).execute((drools, request) -> drools.logicalInsert(new Basis(request)))))
                .addRule(PatternDSL.rule("reserve vacant exact source for a declared activity use").build(
                        PatternDSL.pattern(basis), PatternDSL.pattern(equipment), PatternDSL.pattern(producer), DSL.not(PatternDSL.pattern(claim)), DSL.not(PatternDSL.pattern(pending)), DSL.not(PatternDSL.pattern(usePending)),
                        PatternDSL.pattern(reserve).expr("same request", basis, (request, admitted) -> request.equals(admitted.change()))
                                .expr("exact revision and preimage", equipment, (request, item) -> request.expectedRevision() == item.revision()
                                        && request.expectedItem().equals(item.item()) && item.item().custody() instanceof InventoryCustody.ContainerSlot slot
                                        && slot.containerId().equals(request.source().containerId()))
                                .expr("explicit producer use permission", producer, (request, sender) -> request.operation().producer().equals(sender.owner())
                                        && sender.uses().contains(request.activity().activity().kind())),
                        DSL.on(reserve).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("release only the current exact claim").build(
                        PatternDSL.pattern(basis), PatternDSL.pattern(claim), DSL.not(PatternDSL.pattern(pending)), DSL.not(PatternDSL.pattern(usePending)),
                        PatternDSL.pattern(fullState).expr("equipment returned or positively ejected from storage",
                                state -> state.lastItem().custody() instanceof InventoryCustody.ContainerSlot || state.storedSourceLost() || state.actorReturnDropped()),
                        PatternDSL.pattern(release).expr("same request", basis, (request, admitted) -> request.equals(admitted.change()))
                                .expr("exact retained reservation", claim, (request, retained) -> request.reservation().equals(retained.reservation().operation())),
                        DSL.on(release).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("retain one exact equipment handoff intention").build(
                        PatternDSL.pattern(basis), PatternDSL.pattern(claim), PatternDSL.pattern(equipment), PatternDSL.pattern(producer), DSL.not(PatternDSL.pattern(pending)), DSL.not(PatternDSL.pattern(usePending)),
                        PatternDSL.pattern(transfer).expr("same transfer request", basis, (request, admitted) -> request.equals(admitted.change()))
                                .expr("same unmodified item and revision", equipment, (request, item) -> request.expectedRevision() == item.revision() && request.expectedItem().equals(item.item()))
                                .expr("same reserved borrower", claim, (request, retained) -> ExactEquipmentState.borrowerMatches(retained.reservation(), request))
                                .expr("declared activity use", producer, (request, sender) -> request.operation().producer().equals(sender.owner())
                                        && sender.uses().contains(request.execution().activityKind())),
                        DSL.on(transfer).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("cancel only the exact never-started source transfer").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE), PatternDSL.pattern(pending),
                        PatternDSL.pattern(unused).expr("same unobserved request", pending,
                                (request, retained) -> retained.observed().isEmpty() && retained.request().equals(request.transfer()))
                                .expr("same unchanged equipment", equipment, (request, item) -> request.target().equals(item.owner())
                                        && request.transfer().expectedItem().equals(item.item())),
                        DSL.on(unused).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("observe only this retained native transfer").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE), PatternDSL.pattern(pending),
                        PatternDSL.pattern(observed).expr("same native request", pending, (request, retained) -> retained.accepts(request))
                                .expr("same resource owner", equipment, (request, item) -> request.target().equals(item.owner())),
                        DSL.on(observed).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("retain one use of the exact borrowed melee weapon").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE),
                        PatternDSL.pattern(claim), PatternDSL.pattern(useState),
                        DSL.not(PatternDSL.pattern(pending)), DSL.not(PatternDSL.pattern(usePending)),
                        PatternDSL.pattern(use).expr("same resource preimage", equipment, (request, item) -> request.target().equals(item.owner())
                                && request.expectedRevision() == item.revision() && request.expectedItem().equals(item.item()))
                                .expr("declared loan borrower", claim, (request, retained) -> MeleeEquipmentUse.borrowerMatches(retained.reservation(), request))
                                .expr("fresh loan use", useState, (request, retained) -> retained.fresh(request)),
                        DSL.on(use).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("observe only the retained melee weapon effect").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE),
                        PatternDSL.pattern(usePending), PatternDSL.pattern(useObserved)
                                .expr("same pending native use", usePending, (request, retained) -> retained.accepts(request))
                                .expr("same resource owner", equipment, (request, item) -> request.target().equals(item.owner())),
                        DSL.on(useObserved).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("close only the resolved melee weapon effect").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE),
                        PatternDSL.pattern(usePending), PatternDSL.pattern(useClosed)
                                .expr("same resolved native use", usePending, (request, retained) -> retained.resolved()
                                        && retained.observed().equals(java.util.Optional.of(request.observed())))
                                .expr("same resource owner", equipment, (request, item) -> request.target().equals(item.owner())),
                        DSL.on(useClosed).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))))
                .addRule(PatternDSL.rule("close only the durably resolved native transfer").build(
                        PatternDSL.pattern(equipment).expr("revision capacity", item -> item.revision() < Long.MAX_VALUE), PatternDSL.pattern(pending),
                        PatternDSL.pattern(closed).expr("same resolved native result", pending, (request, retained) -> retained.resolved()
                                        && retained.observed().equals(java.util.Optional.of(request.observed())))
                                .expr("same resource owner", equipment, (request, item) -> request.target().equals(item.owner())),
                        DSL.on(closed).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("dispose only the exact dead borrower hand").build(
                PatternDSL.pattern(fullState).expr("revision capacity", state -> state.revision() < Long.MAX_VALUE),
                PatternDSL.pattern(death).expr("exact unmodified loan and idle resource", fullState, (request, state) -> request.matches(state)),
                DSL.on(death).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("observe this retained equipment death").build(
                PatternDSL.pattern(fullState).expr("revision capacity", state -> state.revision() < Long.MAX_VALUE), PatternDSL.pattern(deathPending),
                PatternDSL.pattern(deathObserved).expr("same unresolved request", deathPending, (request, pendingDeath) -> pendingDeath.request().equals(request.request()) && pendingDeath.observed().isEmpty()),
                DSL.on(deathObserved).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("close this witnessed equipment death").build(
                PatternDSL.pattern(fullState).expr("revision capacity", state -> state.revision() < Long.MAX_VALUE), PatternDSL.pattern(deathPending),
                PatternDSL.pattern(deathClosed).expr("same positive drop receipt", deathPending, (request, pendingDeath) -> pendingDeath.observed().equals(java.util.Optional.of(request.observed()))),
                DSL.on(deathClosed).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("retain the exact weapon participant of a ranged shot").build(
                PatternDSL.pattern(fullState).expr("idle ranged weapon", state -> state.revision() < Long.MAX_VALUE
                        && state.death().pending().isEmpty() && state.transfer().isEmpty() && !state.combatPending()),
                PatternDSL.pattern(ranged).expr("current borrowed weapon and paired ammunition", fullState, (request, state) ->
                        request.target().equals(state.owner()) && request.expectedRevision() == state.revision()
                        && request.expectedItem().equals(state.item()) && state.rangedUse().fresh(request)
                        && state.reservation().filter(loan -> RangedEquipmentUse.borrowerMatches(loan, request)).isPresent()),
                DSL.on(ranged).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("observe only the retained ranged weapon participant").build(
                PatternDSL.pattern(fullState).expr("revision capacity", state -> state.revision() < Long.MAX_VALUE),
                PatternDSL.pattern(rangedPending), PatternDSL.pattern(rangedObserved)
                        .expr("same shared native receipt", rangedPending, (request, retained) -> retained.accepts(request))
                        .expr("same weapon owner", fullState, (request, state) -> request.target().equals(state.owner())),
                DSL.on(rangedObserved).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("close only the resolved ranged weapon participant").build(
                PatternDSL.pattern(fullState).expr("revision capacity", state -> state.revision() < Long.MAX_VALUE),
                PatternDSL.pattern(rangedPending), PatternDSL.pattern(rangedClosed)
                        .expr("same resolved receipt", rangedPending, (request, retained) -> retained.resolved()
                                && retained.observed().equals(java.util.Optional.of(request.observed())))
                        .expr("same weapon owner", fullState, (request, state) -> request.target().equals(state.owner())),
                DSL.on(rangedClosed).execute((drools, request) -> drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("retain the vacant exact ground source for one player").build(
                PatternDSL.pattern(fullState).expr("revision capacity",state->state.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(pickup).expr("current idle ground source",fullState,(request,state)->request.matches(state)),
                DSL.on(pickup).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("observe only the retained exact player pickup").build(
                PatternDSL.pattern(fullState).expr("revision capacity",state->state.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(pickupObserved).expr("same retained pickup",fullState,(request,state)->state.groundPickup().pending()
                    .filter(retainedPickup->retainedPickup.accepts(request)).isPresent()),
                DSL.on(pickupObserved).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("close only a resolved exact player pickup").build(
                PatternDSL.pattern(fullState).expr("revision capacity",state->state.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(pickupClosed).expr("same resolved pickup",fullState,(request,state)->state.groundPickup().pending()
                    .flatMap(EquipmentGroundPickup.Pending::observed).filter(request.observed()::equals).isPresent()),
                DSL.on(pickupClosed).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        var toss=DSL.declarationOf(EquipmentPlayerToss.Prepared.class,"player-toss");
        var tossObserved=DSL.declarationOf(EquipmentPlayerToss.Observed.class,"player-toss-observed");
        var tossClosed=DSL.declarationOf(EquipmentPlayerToss.Closed.class,"player-toss-closed");
        model.addRule(PatternDSL.rule("retain an exact player selected drop").build(
                PatternDSL.pattern(fullState).expr("revision capacity",state->state.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(toss).expr("same idle player item",fullState,(request,state)->request.matches(state)),
                DSL.on(toss).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("observe only the retained player drop").build(
                PatternDSL.pattern(fullState).expr("revision capacity",state->state.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(tossObserved).expr("same unresolved drop",fullState,(request,state)->state.playerToss().pending()
                    .filter(retained->retained.accepts(request)).isPresent()),
                DSL.on(tossObserved).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("close only a resolved player drop").build(
                PatternDSL.pattern(fullState).expr("revision capacity",state->state.revision()<Long.MAX_VALUE),
                PatternDSL.pattern(tossClosed).expr("same resolved drop",fullState,(request,state)->state.playerToss().pending()
                    .flatMap(EquipmentPlayerToss.Pending::observed).filter(request.observed()::equals).isPresent()),
                DSL.on(tossClosed).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        var loss=DSL.declarationOf(EquipmentGroundLoss.Prepared.class,"ground-loss");
        var lossObserved=DSL.declarationOf(EquipmentGroundLoss.Observed.class,"ground-loss-observed");
        var lossClosed=DSL.declarationOf(EquipmentGroundLoss.Closed.class,"ground-loss-closed");
        model.addRule(PatternDSL.rule("exact native ground loss retains its unclaimed current source").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(loss).expr("exact unused source",fullState,(request,state)->request.matches(state)),
                DSL.on(loss).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("only the retained exact ground loss may receive a native outcome").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(lossObserved).expr("same retained outcome",fullState,(request,state)->
                    state.groundLoss().pending().filter(lossPending->lossPending.accepts(request)).isPresent()),
                DSL.on(lossObserved).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("exact ground loss closes only its resolved native receipt").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(lossClosed).expr("same resolved loss",fullState,(request,state)->
                    state.groundLoss().pending().flatMap(EquipmentGroundLoss.Pending::observed).filter(request.observed()::equals).isPresent()),
                DSL.on(lossClosed).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        var menuMove=DSL.declarationOf(EquipmentContainerMove.Request.class,"container-move");
        var menuMoveObserved=DSL.declarationOf(EquipmentContainerMove.Observed.class,"menu-move-observed");
        var menuMoveClosed=DSL.declarationOf(EquipmentContainerMove.Closed.class,"menu-move-closed");
        model.addRule(PatternDSL.rule("exact container quick move retains its unclaimed current item").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(menuMove).expr("exact menu source",fullState,(request,state)->request.matches(state)),
                DSL.on(menuMove).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("only the retained menu move may receive its exact result").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(menuMoveObserved).expr("same menu move result",fullState,(request,state)->
                    state.containerMove().pending().filter(move->move.accepts(request)).isPresent()),
                DSL.on(menuMoveObserved).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("exact menu move closes only its resolved native receipt").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(menuMoveClosed).expr("same resolved menu move",fullState,(request,state)->
                    state.containerMove().pending().flatMap(EquipmentContainerMove.Pending::observed).filter(request.observed()::equals).isPresent()),
                DSL.on(menuMoveClosed).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        var actorDrop=DSL.declarationOf(EquipmentActorDrop.Prepared.class,"actor-drop");
        var actorDropObserved=DSL.declarationOf(EquipmentActorDrop.Observed.class,"actor-drop-observed");
        var actorDropClosed=DSL.declarationOf(EquipmentActorDrop.Closed.class,"actor-drop-closed");
        model.addRule(PatternDSL.rule("return disposal retains the exact current borrower and hand").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(actorDrop).expr("exact borrower hand",fullState,(request,state)->request.matches(state)),
                DSL.on(actorDrop).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("return disposal observes only its retained native operation").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(actorDropObserved).expr("same drop receipt",fullState,(request,state)->
                    state.actorDrop().pending().filter(pendingDrop->pendingDrop.accepts(request)).isPresent()),
                DSL.on(actorDropObserved).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        model.addRule(PatternDSL.rule("return disposal closes only its resolved native receipt").build(
                PatternDSL.pattern(fullState),PatternDSL.pattern(actorDropClosed).expr("same closed drop",fullState,(request,state)->
                    state.actorDrop().pending().flatMap(EquipmentActorDrop.Pending::observed).filter(request.observed()::equals).isPresent()),
                DSL.on(actorDropClosed).execute((drools,request)->drools.logicalInsert(new Admitted(request)))));
        var config = KieServices.Factory.get().newKieBaseConfiguration(null, ExactEquipmentRules.class.getClassLoader());
        pool = KieBaseBuilder.createKieBaseFromModel(model, config).newKieSessionsPool(workers);
    }
    public boolean admits(ExactEquipmentState state, ExactEquipmentChange request) {
        if (state.maintenance().isPresent() && !(request instanceof EquipmentMaintenance.Applied) && !(request instanceof EquipmentMaintenance.Cancelled)) return false;
        if (state.coldUse().pending().isPresent()) return false;
        if(state.actorDrop().pending().isPresent() && !(request instanceof EquipmentActorDrop.Observed) && !(request instanceof EquipmentActorDrop.Closed))return false;
        if(state.containerMove().pending().isPresent() && !(request instanceof EquipmentContainerMove.Observed) && !(request instanceof EquipmentContainerMove.Closed))return false;
        if(state.retired() && !(request instanceof EquipmentGroundLoss.Observed) && !(request instanceof EquipmentGroundLoss.Closed)
                && !(request instanceof EquipmentGroundPickup.Observed) && !(request instanceof EquipmentGroundPickup.Closed))return false;
        if(state.groundLoss().active() && !(request instanceof EquipmentGroundLoss.Prepared)
                && !(request instanceof EquipmentGroundLoss.Observed) && !(request instanceof EquipmentGroundLoss.Closed))return false;
        if(state.playerToss().pending().isPresent() && !(request instanceof EquipmentPlayerToss.Observed) && !(request instanceof EquipmentPlayerToss.Closed))return false;
        if(state.groundPickup().pending().isPresent() && !(request instanceof EquipmentGroundPickup.Observed) && !(request instanceof EquipmentGroundPickup.Closed))return false;
        if (state.death().pending().isPresent() && !(request instanceof EquipmentDeath.Observed) && !(request instanceof EquipmentDeath.Closed)) return false;
        if (state.rangedUse().pending().isPresent() && !(request instanceof RangedEquipmentUse.Observed) && !(request instanceof RangedEquipmentUse.Closed)) return false;
        var session = pool.newKieSession();
        try {
            session.insert(new Equipment(state.owner(), state.lastItem(), state.revision()));
            state.acceptedSequences().forEach((owner, sequence) -> session.insert(new Producer(owner, sequence, state.permittedUses().get(owner))));
            state.reservation().ifPresent(reserve -> session.insert(new Claim(reserve))); state.transfer().ifPresent(session::insert);
            session.insert(state); state.death().pending().ifPresent(session::insert);
            session.insert(state.meleeUse()); state.meleeUse().pending().ifPresent(session::insert); session.insert(request);
            state.rangedUse().pending().ifPresent(session::insert);
            if (session.fireAllRules(8) == 8) throw new IllegalStateException("equipment rule activation bound exceeded");
            return session.getObjects(Admitted.class::isInstance).stream().map(Admitted.class::cast).anyMatch(result -> result.change().equals(request));
        } finally { session.dispose(); }
    }
    @Override public void close() { pool.shutdown(); }
}
