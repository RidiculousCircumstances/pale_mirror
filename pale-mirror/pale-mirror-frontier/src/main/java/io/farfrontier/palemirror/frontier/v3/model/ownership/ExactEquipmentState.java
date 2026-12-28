package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** One exact equipment owner. A family keeps a reference to this claim, not its own authoritative reservation copy. */
public record ExactEquipmentState(CanonicalOwnerId owner, ExactItemStack lastItem, long revision,
        Map<CanonicalOwnerId, Set<ActorActivityKind>> permittedUses, Map<CanonicalOwnerId, Long> acceptedSequences,
        Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentChange> lastAccepted,
        Optional<PendingTransfer> transfer, Optional<ExactEquipmentChange.TransferTerminal> lastSettled, MeleeEquipmentUse.State meleeUse, EquipmentDeath.State death, RangedEquipmentUse.State rangedUse,
                EquipmentGroundPickup.State groundPickup, EquipmentPlayerToss.State playerToss, EquipmentGroundLoss.State groundLoss, EquipmentContainerMove.State containerMove, EquipmentActorDrop.State actorDrop,
                        ColdEquipmentUse.State coldUse, Optional<ExactEquipmentChange.WorkUsed> lastWork) {
    public record PendingTransfer(ExactEquipmentChange.TransferRequest request, Optional<ExactEquipmentChange.Observed> observed) {
        public PendingTransfer {
            Objects.requireNonNull(request); Objects.requireNonNull(observed);
            if (observed.filter(value -> !value.transfer().equals(request)).isPresent()) throw new IllegalArgumentException("foreign equipment outcome");
        }
        public boolean accepts(ExactEquipmentChange.Observed value) {
            if (!value.transfer().equals(request)) return false;
            return observed.isEmpty() || observed.equals(Optional.of(value)) || observed.filter(previous ->
                    previous.outcome() == ExactEquipmentChange.Outcome.AMBIGUOUS && previous.nativeTicket().equals(value.nativeTicket())
                    && previous.operation().equals(value.operation()) && previous.nativeFingerprint().equals(value.nativeFingerprint())).isPresent();
        }
        public boolean resolved() { return observed.filter(value -> value.outcome() != ExactEquipmentChange.Outcome.AMBIGUOUS).isPresent(); }
    }
    public static final int MAX_CONTROLLERS = 8;
    public ExactEquipmentState {
        Objects.requireNonNull(lastWork); Objects.requireNonNull(coldUse);
                Objects.requireNonNull(actorDrop);Objects.requireNonNull(containerMove);Objects.requireNonNull(groundLoss);Objects.requireNonNull(playerToss);Objects.requireNonNull(groundPickup);
        if(playerToss.pending().isPresent() && groundPickup.pending().isPresent())throw new IllegalArgumentException("competing exact native custody operations");
        Objects.requireNonNull(rangedUse); Objects.requireNonNull(death); Objects.requireNonNull(meleeUse); Objects.requireNonNull(owner); Objects.requireNonNull(lastItem); Objects.requireNonNull(reservation);
        Objects.requireNonNull(lastAccepted); Objects.requireNonNull(transfer); Objects.requireNonNull(lastSettled);
        permittedUses = permittedUses.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
        acceptedSequences = Map.copyOf(acceptedSequences);
        if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.subject().equals(lastItem.id()) || revision < 0
                || permittedUses.isEmpty() || permittedUses.size() > MAX_CONTROLLERS || !permittedUses.keySet().equals(acceptedSequences.keySet())
                || permittedUses.values().stream().anyMatch(Set::isEmpty)
                || revision == 0 && (lastWork.isPresent() || !coldUse.equals(ColdEquipmentUse.State.empty()) || reservation.isPresent() || lastAccepted.isPresent() || transfer.isPresent() || lastSettled.isPresent()
                    || !actorDrop.equals(EquipmentActorDrop.State.empty())
                    || !containerMove.equals(EquipmentContainerMove.State.empty()) || !groundLoss.equals(EquipmentGroundLoss.State.empty()) || !playerToss.equals(EquipmentPlayerToss.State.empty())
                    || !groundPickup.equals(EquipmentGroundPickup.State.empty()) || !rangedUse.equals(RangedEquipmentUse.State.empty())
                || !meleeUse.equals(MeleeEquipmentUse.State.empty()) || !death.equals(EquipmentDeath.State.empty())))
            throw new IllegalArgumentException("equipment state lacks its exact item, bounded controllers or initial revision");
        for (var controller : acceptedSequences.entrySet()) {
            if (!controller.getKey().world().equals(owner.world()) || !controller.getKey().subject().equals(lastItem.economicOwnerId())
                    || controller.getKey().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.CULTIVATION
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.FORESTRY
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.EXTRACTION
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.LOGISTICS
                    || controller.getValue() < 0)
                throw new IllegalArgumentException("equipment use requires its declared economic owner's controller");
        }
        var uses = permittedUses; var sequences = acceptedSequences;
        reservation.ifPresent(claim -> {
            if (!claim.target().equals(owner) || claim.expectedRevision() >= revision
                    || sequences.getOrDefault(claim.operation().producer(), -1L) < claim.operation().sequence()
                    || !uses.getOrDefault(claim.operation().producer(), Set.of()).contains(claim.activity().activity().kind()))
                throw new IllegalArgumentException("equipment claim lost its exact accepted use");
        });
        transfer.ifPresent(pending -> {
            var request = pending.request(); var claim = reservation.orElseThrow(() -> new IllegalArgumentException("transfer lost its claim"));
            var expected = pending.observed().filter(value -> value.outcome() == ExactEquipmentChange.Outcome.APPLIED).isPresent()
                    ? request.expectedItem().withCustody(request.successor()) : request.expectedItem();
            if (!request.target().equals(owner) || request.expectedRevision() >= revision || !expected.equals(lastItem)
                    || sequences.getOrDefault(request.operation().producer(), -1L) < request.operation().sequence() || !borrowerMatches(claim, request))
                throw new IllegalArgumentException("pending equipment transfer lost its exact current item/claim");
        });
        lastSettled.ifPresent(done -> {
            if (!done.target().equals(owner) || done.transfer().expectedRevision() >= revision
                    || sequences.getOrDefault(done.transfer().operation().producer(), -1L) < done.transfer().operation().sequence())
                throw new IllegalArgumentException("equipment settlement is foreign or from the future");
        });
        MeleeEquipmentUse.validate(owner, lastItem, revision, reservation, transfer, meleeUse);
        RangedEquipmentUse.validate(owner, lastItem, revision, reservation, transfer, meleeUse, death, rangedUse);
        EquipmentDeath.validate(owner, lastItem, revision, reservation, transfer, meleeUse, death);
        EquipmentGroundPickup.validate(owner,lastItem,revision,reservation,transfer,meleeUse,rangedUse,death,groundPickup);
        if(groundPickup.retired() && (reservation.isPresent() || transfer.isPresent() || meleeUse.pending().isPresent()
                || rangedUse.pending().isPresent() || death.pending().isPresent() || playerToss.pending().isPresent()
                || groundLoss.active() || groundLoss.retired() || actorDrop.pending().isPresent() || containerMove.pending().isPresent()))
            throw new IllegalArgumentException("creative-discarded equipment cannot retain another active use");
        EquipmentPlayerToss.validate(owner,lastItem,revision,reservation,transfer,meleeUse,rangedUse,death,playerToss);
        EquipmentGroundLoss.validate(owner,lastItem,revision,reservation,transfer,meleeUse,rangedUse,death,groundPickup,playerToss,groundLoss);
        containerMove.pending().ifPresent(value->{
            var request=value.request();var expected=value.observed().filter(result->result.outcome()==ExactEquipmentChange.Outcome.APPLIED)
                    .map(ignored->request.successor()).orElse(request.expectedItem());
            if(!request.target().equals(owner) || request.expectedRevision()>=revision || !expected.equals(lastItem)
                    || !reservation.equals(request.expectedReservation())
                    || transfer.isPresent() || meleeUse.pending().isPresent() || rangedUse.pending().isPresent()
                    || death.pending().isPresent() || groundPickup.pending().isPresent() || playerToss.pending().isPresent() || groundLoss.active() || groundLoss.retired())
                throw new IllegalArgumentException("exact menu move lost its exclusive current item");
        });
        containerMove.lastClosed().ifPresent(value->{
            if(!value.target().equals(owner) || value.observed().request().expectedRevision()>=revision)
                throw new IllegalArgumentException("foreign or future exact menu move closure");
        });
        actorDrop.pending().ifPresent(value->{
            var request=value.request();var expected=value.observed().filter(result->result.outcome()==ExactEquipmentChange.Outcome.APPLIED)
                    .map(ignored->request.successor()).orElse(request.expectedItem());
            if(!request.target().equals(owner) || request.expectedRevision()>=revision || !expected.equals(lastItem)
                    || reservation.filter(loan->loan.operation().equals(request.reservation())).isEmpty()
                    || sequences.getOrDefault(request.operation().producer(),-1L)<request.operation().sequence()
                    || transfer.isPresent() || meleeUse.pending().isPresent() || rangedUse.pending().isPresent() || death.pending().isPresent()
                    || groundPickup.pending().isPresent() || playerToss.pending().isPresent() || groundLoss.active() || groundLoss.retired() || containerMove.pending().isPresent())
                throw new IllegalArgumentException("actor drop lost its exclusive item, loan or native departure");
        });
        actorDrop.lastClosed().ifPresent(value->{
            if(!value.target().equals(owner) || value.observed().request().expectedRevision()>=revision
                    || sequences.getOrDefault(value.observed().request().operation().producer(),-1L)<value.observed().request().operation().sequence())
                throw new IllegalArgumentException("foreign or future actor equipment drop closure");
        });
        lastWork.ifPresent(value -> {
            if (!value.target().equals(owner) || sequences.getOrDefault(value.operation().producer(), -1L) < value.operation().sequence())
                throw new IllegalArgumentException("work adoption receipt has another item or future operation");
        });
        var pending = transfer; var settled = lastSettled;
        var combatUse = meleeUse;
        coldUse.pending().ifPresent(value -> {
            if (!value.request().target().equals(owner) || value.request().expectedRevision() >= revision
                    || sequences.getOrDefault(value.request().operation().producer(), -1L) < value.request().operation().sequence()
                    || !lastItem.equals(value.lease().isPresent() ? value.request().successor() : value.request().source().item()))
                throw new IllegalArgumentException("COLD item continuation lost its exact item or controller");
        });
        coldUse.last().ifPresent(value -> { if (!value.target().equals(owner)) throw new IllegalArgumentException("foreign COLD item closure"); });
        lastAccepted.ifPresent(change -> {
            if (!change.target().equals(owner)) throw new IllegalArgumentException("equipment receipt belongs to another owner");
            if (change instanceof EquipmentMaintenance.Prepared prepared) {
                if (!prepared.before().equals(lastItem) || !reservation.equals(Optional.of(prepared.claim())))
                    throw new IllegalArgumentException("maintenance marker lost its exact preimage or loan");
            } else if (change instanceof ColdEquipmentUse.Prepared || change instanceof ColdEquipmentUse.Applied || change instanceof ColdEquipmentUse.Closed) {
                if (!coldUse.accepted(change)) throw new IllegalArgumentException("equipment receipt lost its COLD continuation");
            } else if(change instanceof EquipmentActorDrop.Prepared || change instanceof EquipmentActorDrop.Observed || change instanceof EquipmentActorDrop.Closed) {
                if(!actorDrop.accepted(change))throw new IllegalArgumentException("equipment receipt lost its actor drop");
            } else if(change instanceof EquipmentContainerMove.Request || change instanceof EquipmentContainerMove.Observed || change instanceof EquipmentContainerMove.Closed) {
                if(!containerMove.accepted(change))throw new IllegalArgumentException("equipment receipt lost its retained menu move");
            } else if(change instanceof EquipmentGroundLoss.Prepared || change instanceof EquipmentGroundLoss.Observed || change instanceof EquipmentGroundLoss.Closed) {
                if(!groundLoss.accepted(change))throw new IllegalArgumentException("equipment receipt lost its retained loss");
            } else if(change instanceof EquipmentPlayerToss.Prepared || change instanceof EquipmentPlayerToss.Observed || change instanceof EquipmentPlayerToss.Closed) {
                if(!playerToss.accepted(change))throw new IllegalArgumentException("equipment receipt lost its retained player toss");
            } else if (change instanceof EquipmentGroundPickup.Prepared || change instanceof EquipmentGroundPickup.Observed || change instanceof EquipmentGroundPickup.Closed) {
                if (!groundPickup.accepted(change)) throw new IllegalArgumentException("equipment receipt lost its exact ground pickup");
            } else if (change instanceof EquipmentDeath.Prepared || change instanceof EquipmentDeath.Observed || change instanceof EquipmentDeath.Closed) {
                if (!death.accepted(change)) throw new IllegalArgumentException("equipment receipt lost its exact death disposition");
            } else if (change instanceof RangedEquipmentUse.Prepared || change instanceof RangedEquipmentUse.Observed || change instanceof RangedEquipmentUse.Closed) {
                if (!rangedUse.accepted(change)) throw new IllegalArgumentException("equipment receipt lost its exact ranged use");
            } else if (change instanceof MeleeEquipmentUse.Prepared || change instanceof MeleeEquipmentUse.Observed || change instanceof MeleeEquipmentUse.Closed) {
                if (!combatUse.accepted(change)) throw new IllegalArgumentException("equipment receipt lost its exact melee use");
            } else if (change instanceof ExactEquipmentChange.Unattempted unused) {
                var request = unused.transfer();
                if (!settled.equals(Optional.of(unused)))
                    throw new IllegalArgumentException("unused equipment receipt lost its exact request, item or reservation");
            } else if (change instanceof ExactEquipmentChange.Observed observed) {
                if (pending.flatMap(PendingTransfer::observed).filter(observed::equals).isEmpty()) throw new IllegalArgumentException("equipment receipt lost its pending outcome");
            } else if (change instanceof ExactEquipmentChange.Closed closed) {
                if (!settled.equals(Optional.of(closed))) throw new IllegalArgumentException("equipment receipt lost its exact native closure");
            } else if (sequences.getOrDefault(change.operation().producer(), -1L) < change.operation().sequence())
                throw new IllegalArgumentException("equipment receipt lost its exact controller");
        });
    }

    public static ExactEquipmentState fresh(CanonicalOwnerId owner, ExactItemStack lastItem,
            Map<CanonicalOwnerId, Set<ActorActivityKind>> permittedUses) {
        var sequences = new java.util.LinkedHashMap<CanonicalOwnerId, Long>(); permittedUses.keySet().forEach(controller -> sequences.put(controller, 0L));
        return new ExactEquipmentState(owner, lastItem, 0, permittedUses, sequences, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(), RangedEquipmentUse.State.empty(),
                EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(), EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), EquipmentActorDrop.State.empty(), ColdEquipmentUse.State.empty(),
                        java.util.Optional.empty());
    }
    /** Positive completed native egress, still tied to this exact outstanding loan.
     * Absence of a block or a coincidentally matching ground item cannot release it. */
    public boolean storedSourceLost() {
        return containerMove.pending().isEmpty() && containerMove.lastClosed().filter(closed->closed.observed().outcome()==ExactEquipmentChange.Outcome.APPLIED
                && closed.observed().request() instanceof EquipmentContainerMove.DropPrepared drop
                && drop.expectedReservation().isPresent() && drop.expectedReservation().equals(reservation) && drop.successor().equals(lastItem)).isPresent();
    }
    /** A current canonical external custody (or proven loss), without an unfinished
     * hand/storage departure. The native death owner still requires its actual empty-hand snapshot. */
    public boolean bodyCustodyReleased(io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        return currentItem().filter(item->item.custody().equals(new InventoryCustody.Actor(actor))).isEmpty()
                && transfer.isEmpty() && !combatPending() && death.pending().isEmpty() && containerMove.pending().isEmpty() && actorDrop.pending().isEmpty();
    }
    public boolean actorReturnDropped() {
        return actorDrop.pending().isEmpty() && actorDrop.lastClosed().filter(closed->closed.observed().outcome()==ExactEquipmentChange.Outcome.APPLIED
                && reservation.filter(loan->loan.operation().equals(closed.observed().request().reservation())).isPresent()
                && closed.observed().request().successor().equals(lastItem)).isPresent();
    }
    /** Another activity changed this tool after the claim was written, so the claim can never be accepted. */
    public boolean claimLost(ExactEquipmentChange request) {
        return request instanceof ExactEquipmentChange.Reserve claim && revision > claim.expectedRevision()
                && !reservation.equals(Optional.of(claim));
    }
    public boolean retired(){return groundLoss.retired() || groundPickup.retired();}
    public Optional<ExactItemStack> currentItem(){return retired()?Optional.empty():Optional.of(lastItem);}
    /** Historical image is not a resurrectable live stack after a proven loss. */
    public ExactItemStack item(){return currentItem().orElseThrow(()->new IllegalStateException("retired exact item has no current stack"));}
    /** Technical closure of item mutations, independent of the borrowing activity. */
    public Optional<EquipmentMaintenance.Prepared> maintenance() {
        return lastAccepted.filter(EquipmentMaintenance.Prepared.class::isInstance).map(EquipmentMaintenance.Prepared.class::cast);
    }
    /** Current settled hand fact, independent of the last transfer protocol.
     * The caller must separately hold the body's exact insertion/adoption permission. */
    public boolean permitsPrivateHand(SubjectId actor) {
        return !retired() && !nativePending() && item().custody().equals(new InventoryCustody.Actor(actor));
    }
    public Optional<ExactEquipmentChange.Closed> lastClosedTransfer() {
        return lastSettled.filter(ExactEquipmentChange.Closed.class::isInstance).map(ExactEquipmentChange.Closed.class::cast);
    }
    /** A bounded terminal receipt survives unrelated item events until the next transfer settles. */
    public Optional<ExactEquipmentChange.Outcome> transferOutcome(ExactEquipmentChange.TransferRequest request) {
        return lastSettled.filter(value -> value.transfer().equals(request)).map(value -> value instanceof ExactEquipmentChange.Closed closed
                ? closed.observed().outcome() : ExactEquipmentChange.Outcome.UNUSED);
    }
    public boolean nativePending() {
        return maintenance().isPresent() || coldUse.pending().isPresent() || transfer.isPresent() || combatPending() || death.pending().isPresent() || actorDrop.pending().isPresent()
                || containerMove.pending().isPresent() || groundLoss.pending().isPresent() || playerToss.pending().isPresent() || groundPickup.pending().isPresent();
    }
    public boolean combatPending() { return meleeUse.pending().isPresent() || rangedUse.pending().isPresent(); }
    public ExactEquipmentState apply(ExactEquipmentChange change) {
        if (lastAccepted.equals(Optional.of(change))) return this;
        if (change instanceof EquipmentMaintenance.Prepared prepared) {
            if (!prepared.current(this)) throw new IllegalArgumentException("stale or busy repair target");
            var sequences = new java.util.HashMap<>(acceptedSequences); sequences.put(change.operation().producer(), change.operation().sequence());
            return next(lastItem, sequences, reservation, change, Optional.empty(), lastSettled);
        }
        if (change instanceof EquipmentMaintenance.Applied || change instanceof EquipmentMaintenance.Cancelled) {
            var prepared = change instanceof EquipmentMaintenance.Applied applied ? applied.request() : ((EquipmentMaintenance.Cancelled) change).request();
            if (!EquipmentMaintenance.currentOutcome(this, change))
                throw new IllegalArgumentException("maintenance outcome has another preimage, owner or marker");
            var sequences = new java.util.HashMap<>(acceptedSequences); sequences.put(change.operation().producer(), change.operation().sequence());
            return next(change instanceof EquipmentMaintenance.Applied ? prepared.after() : lastItem, sequences, reservation, change, Optional.empty(), lastSettled);
        }
        if (maintenance().isPresent()) throw new IllegalArgumentException("station maintenance consequence is outstanding");
        if (change instanceof ExactEquipmentChange.WorkUsed work) {
            if (lastWork.equals(Optional.of(work))) return this;
            if (!work.current(this)) throw new IllegalArgumentException("work consequence lost its completed item or exact loan");
            var sequences = new java.util.HashMap<>(acceptedSequences); sequences.put(work.operation().producer(), work.operation().sequence());
            return new ExactEquipmentState(owner, work.use().after(), Math.incrementExact(revision), permittedUses, sequences, reservation, Optional.of(work),
                    transfer, lastSettled, meleeUse, death, rangedUse, groundPickup, playerToss, groundLoss, containerMove, actorDrop, coldUse, Optional.of(work));
        }
        if (change instanceof ColdEquipmentUse.Prepared || change instanceof ColdEquipmentUse.Applied || change instanceof ColdEquipmentUse.Closed)
            return ColdEquipmentUse.apply(this, change);
        if (coldUse.pending().isPresent()) throw new IllegalArgumentException("COLD item source handoff is outstanding");
        if(change instanceof EquipmentActorDrop.Prepared || change instanceof EquipmentActorDrop.Observed || change instanceof EquipmentActorDrop.Closed)
            return EquipmentActorDrop.apply(this,change);
        if(actorDrop.pending().isPresent())throw new IllegalArgumentException("actor equipment drop is outstanding");
        if(change instanceof EquipmentContainerMove.Request || change instanceof EquipmentContainerMove.Observed || change instanceof EquipmentContainerMove.Closed)
            return EquipmentContainerMove.apply(this,change);
        if(containerMove.pending().isPresent())throw new IllegalArgumentException("exact menu move is outstanding");
        if(change instanceof EquipmentGroundLoss.Prepared || change instanceof EquipmentGroundLoss.Observed || change instanceof EquipmentGroundLoss.Closed)
            return EquipmentGroundLoss.apply(this,change);
        if(retired() && !(change instanceof EquipmentGroundPickup.Observed) && !(change instanceof EquipmentGroundPickup.Closed)
                || groundLoss.active())throw new IllegalArgumentException("exact item is retired or its loss is outstanding");
        if(change instanceof EquipmentPlayerToss.Prepared || change instanceof EquipmentPlayerToss.Observed || change instanceof EquipmentPlayerToss.Closed)
            return EquipmentPlayerToss.apply(this,change);
        if(playerToss.pending().isPresent())throw new IllegalArgumentException("equipment player toss is outstanding");
        if (change instanceof EquipmentGroundPickup.Prepared || change instanceof EquipmentGroundPickup.Observed || change instanceof EquipmentGroundPickup.Closed)
            return EquipmentGroundPickup.apply(this,change);
        if (groundPickup.pending().isPresent()) throw new IllegalArgumentException("equipment ground pickup is outstanding");
        if (change instanceof RangedEquipmentUse.Prepared || change instanceof RangedEquipmentUse.Observed || change instanceof RangedEquipmentUse.Closed)
            return RangedEquipmentUse.apply(this, change);
        if (change instanceof EquipmentDeath.Prepared || change instanceof EquipmentDeath.Observed || change instanceof EquipmentDeath.Closed)
            return EquipmentDeath.apply(this, change);
        if (change instanceof MeleeEquipmentUse.Prepared || change instanceof MeleeEquipmentUse.Observed || change instanceof MeleeEquipmentUse.Closed)
            return MeleeEquipmentUse.apply(this, change);
        if (lastAccepted.equals(Optional.of(change)) || change instanceof ExactEquipmentChange.Reserve reserve && reservation.equals(Optional.of(reserve))
                || change instanceof ExactEquipmentChange.TransferTerminal terminal && lastSettled.equals(Optional.of(terminal))
                || change instanceof ExactEquipmentChange.Observed observed && lastClosedTransfer().filter(done -> done.observed().equals(observed)).isPresent()) return this;
        if (!change.target().equals(owner) || revision == Long.MAX_VALUE) throw new IllegalArgumentException("foreign or exhausted equipment operation");
        if (change instanceof ExactEquipmentChange.Unattempted unused) {
            var pending = transfer.orElseThrow(() -> new IllegalArgumentException("unused equipment request is not pending"));
            if (!pending.request().equals(unused.transfer()) || pending.observed().isPresent()
                    || !lastItem.equals(unused.transfer().expectedItem()))
                throw new IllegalArgumentException("unused equipment request differs or already has a physical outcome");
            return next(lastItem, acceptedSequences, reservation, change, Optional.empty(), Optional.of(unused));
        }
        if (change instanceof ExactEquipmentChange.Observed observed) {
            var pending = transfer.orElseThrow(() -> new IllegalArgumentException("native outcome without a retained equipment transfer"));
            if (!pending.accepts(observed)) throw new IllegalArgumentException("native outcome replaced its request, ticket or resolved result");
            var nextItem = observed.outcome() == ExactEquipmentChange.Outcome.APPLIED
                    ? pending.request().expectedItem().withCustody(pending.request().successor()) : pending.request().expectedItem();
            return next(nextItem, acceptedSequences, reservation, change,
                    Optional.of(new PendingTransfer(pending.request(), Optional.of(observed))), lastSettled);
        }
        if (change instanceof ExactEquipmentChange.Closed closed) {
            var pending = transfer.orElseThrow(() -> new IllegalArgumentException("native closure without retained transfer"));
            if (!pending.resolved() || !pending.observed().equals(Optional.of(closed.observed())))
                throw new IllegalArgumentException("native closure differs from the retained resolved equipment outcome");
            return next(lastItem, acceptedSequences, reservation, change, Optional.empty(), Optional.of(closed));
        }
        if (death.pending().isPresent() || transfer.isPresent() || combatPending() || !acceptedSequences.containsKey(change.operation().producer())
                || change.operation().sequence() <= acceptedSequences.get(change.operation().producer()))
            throw new IllegalArgumentException("busy, repeated or foreign equipment operation");
        var sequences = new java.util.LinkedHashMap<>(acceptedSequences); sequences.put(change.operation().producer(), change.operation().sequence());
        if (change instanceof ExactEquipmentChange.Reserve reserve) {
            if (reservation.isPresent() || reserve.expectedRevision() != revision || !reserve.expectedItem().equals(lastItem)
                    || !permittedUses.get(reserve.operation().producer()).contains(reserve.activity().activity().kind())
                    || !(lastItem.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(reserve.source().containerId()))
                throw new IllegalArgumentException("equipment use has a stale, claimed or foreign exact source");
            return next(lastItem, sequences, Optional.of(reserve), change, Optional.empty(), lastSettled);
        }
        if (change instanceof ExactEquipmentChange.TransferRequest request) {
            if (request.expectedRevision() != revision || !request.expectedItem().equals(lastItem)
                    || reservation.filter(claim -> borrowerMatches(claim, request)).isEmpty()
                    || !permittedUses.get(request.operation().producer()).contains(request.execution().activityKind()))
                throw new IllegalArgumentException("equipment transfer has a stale source, claim or activity");
            return next(lastItem, sequences, reservation, change, Optional.of(new PendingTransfer(request, Optional.empty())), lastSettled);
        }
        var release = (ExactEquipmentChange.Release) change;
        if (!(lastItem.custody() instanceof InventoryCustody.ContainerSlot) && !storedSourceLost() && !actorReturnDropped()
                || reservation.filter(claim -> claim.operation().equals(release.reservation())).isEmpty())
            throw new IllegalArgumentException("release lacks the current stored equipment claim; held equipment must first return");
        return next(lastItem, sequences, Optional.empty(), change, Optional.empty(), lastSettled);
    }
    /** The same retained task may resume with a newer execution generation.
     * A different actor, work identity or activity never inherits its loan. */
    public static boolean borrowerMatches(ExactEquipmentChange.Reserve claim, io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId execution) {
        var activity = claim.activity().activity();
        return claim.activity().target().subject().equals(execution.actorId()) && activity.kind() == execution.activityKind()
                && activity.owner().equals(execution.activityOwnerId()) && execution.generation() >= claim.activity().successor().generation();
    }
    public static boolean borrowerMatches(ExactEquipmentChange.Reserve claim, ExactEquipmentChange.TransferRequest request) {
        var activity = claim.activity().activity(); var execution = request.execution();
        return claim.operation().equals(request.reservation()) && claim.activity().target().subject().equals(execution.actorId())
                && activity.kind() == execution.activityKind() && activity.owner().equals(execution.activityOwnerId())
                && (request.visit().direction() != ActorContainerItemOrder.Direction.TAKE
                    || request.endpoint().equals(claim.source()));
    }
    private ExactEquipmentState next(ExactItemStack nextItem, Map<CanonicalOwnerId, Long> sequences,
            Optional<ExactEquipmentChange.Reserve> claim, ExactEquipmentChange accepted,
            Optional<PendingTransfer> pending, Optional<ExactEquipmentChange.TransferTerminal> settled) {
        return new ExactEquipmentState(owner, nextItem, Math.incrementExact(revision), permittedUses, sequences, claim, Optional.of(accepted),
                pending, settled, meleeUse, death, rangedUse, groundPickup, playerToss, groundLoss, containerMove, actorDrop, coldUse, lastWork);
    }
}
