package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.Objects;
import java.util.Optional;

/** One bounded receipt suffices for immediate retries; older callers must reconcile against the current facts. */
public record ActorBodyOwnerState(ActorBodyState body, Optional<ActorBodyOwnerEvent> lastAccepted, Optional<ActorColdTravel> travel) {
    public ActorBodyOwnerState(ActorBodyState body, Optional<ActorBodyOwnerEvent> lastAccepted) { this(body, lastAccepted, Optional.empty()); }
    public ActorBodyOwnerState {
        Objects.requireNonNull(body); Objects.requireNonNull(lastAccepted); Objects.requireNonNull(travel);
        travel.ifPresent(journey -> journey.vacancy().require(body));
        if (lastAccepted.filter(event -> !event.owner().equals(body.owner())).isPresent())
            throw new IllegalArgumentException("body receipt belongs to another owner");
    }
    public long sequence() { return lastAccepted.map(event -> event.predecessorSequence() + 1).orElse(0L); }
    public ActorBodyOwnerState apply(ActorBodyOwnerEvent event, WorldBounds bounds) {
        if (lastAccepted.equals(Optional.of(event))) return this;
        if (sequence() != event.predecessorSequence()
                || lastAccepted.filter(previous -> previous.operation().equals(event.operation())).isPresent())
            throw new IllegalArgumentException("body operation has a stale predecessor or reused identity");
        if (!body.owner().equals(event.owner())) throw new IllegalArgumentException("foreign body recovery operation");
        if (event.change() instanceof ActorBodyOwnerEvent.ColdSettled settled) {
            settled.vacancy().require(body);
            long rise = (long) settled.landing().y() - body.location().supportingSurface().y();
            var profile = body.location().navigationProfile();
            if (travel.isPresent() || !body.location().body().equals(settled.from()) || body.location().departurePose().isPresent()
                    || !bounds.contains(settled.landing().support()) || rise > profile.stepUpBlocks() || -rise > profile.dropBlocks())
                throw new IllegalArgumentException("COLD settling lost its vacant pose or bounded vertical contact");
            var moved = new ActorBodyState(body.owner(), body.location().withBody(settled.landing().standingBody()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.SeatExited exited) {
            var contact = exited.contact(); contact.require(this);
            if (!bounds.contains(contact.destination().support())) throw new IllegalArgumentException("seat exit leaves world bounds");
            var moved = new ActorBodyState(body.owner(), body.location().withBody(contact.destination().standingBody()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.ColdRecovered recovered) {
            recovered.vacancy().require(body); recovered.request().require(body);
            var next = new ActorBodyState(body.owner(), body.location().withPhysicalObservation(body.location().body(), body.location().condition().withHealth(recovered.request().after()), body.location().departurePose()), body.recovery());
            return new ActorBodyOwnerState(next, Optional.of(event), travel);
        }
        if (event.change() instanceof ActorBodyOwnerEvent.TravelStarted started) {
            if (travel.isPresent()) throw new IllegalArgumentException("body already retains a COLD trajectory");
            started.travel().vacancy().require(body);
            if (!started.travel().journey().route().getFirst().equals(body.location().supportingSurface()))
                throw new IllegalArgumentException("COLD departure has another canonical origin");
            for (var surface : started.travel().journey().route())
                if (!bounds.contains(surface.support())) throw new IllegalArgumentException("COLD route leaves declared world bounds");
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(started.travel()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.TravelCheckpointed checkpoint) {
            if (!travel.equals(Optional.of(checkpoint.expected()))) throw new IllegalArgumentException("body checkpoint names another retained trajectory");
            var surface = checkpoint.expected().journey().route().get(checkpoint.routeIndex());
            var moved = new ActorBodyState(body.owner(), body.location().withBody(io.farfrontier.palemirror.frontier.v3.model.BodyPosition.above(surface)), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (travel.isPresent()) throw new IllegalArgumentException("physical admission must first checkpoint the retained COLD trajectory");
        return new ActorBodyOwnerState(event.apply(body, bounds), Optional.of(event), Optional.empty());
    }
}
