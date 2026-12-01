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
    public ActorBodyPose poseAt(long tick) {
        if (travel.isPresent()) {
            var journey = travel.orElseThrow().journey();
            if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney geographic)
                return new ActorBodyPose.Transit(geographic.pointAt(tick), geographic.paused());
            var local = (io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute) journey;
            // The graph's semantic origin may be an edge support. Until the
            // first actual step, the owned fractional contact remains the pose.
            if (local.indexAt(tick) == 0) return new ActorBodyPose.Supported(body.location().contact());
            var surface = local.surfaceAt(tick);
            return new ActorBodyPose.Supported(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(surface, surface.x() + .5, surface.y() + 1, surface.z() + .5));
        }
        return new ActorBodyPose.Supported(body.location().contact());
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
            if (travel.isPresent() || !body.location().body().equals(settled.from())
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
            var next = new ActorBodyState(body.owner(), body.location().withObserved(body.location().body(), body.location().condition().withHealth(recovered.request().after())), body.recovery());
            return new ActorBodyOwnerState(next, Optional.of(event), travel);
        }
        if (event.change() instanceof ActorBodyOwnerEvent.TravelStarted started) {
            if (travel.isPresent()) throw new IllegalArgumentException("body already retains a COLD trajectory");
            started.travel().vacancy().require(body);
            var journey = started.travel().journey();
            if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute local) {
                if (!local.route().getFirst().equals(body.location().supportingSurface()))
                    throw new IllegalArgumentException("COLD departure has another canonical origin");
                for (var surface : local.route()) if (!bounds.contains(surface.support())) throw new IllegalArgumentException("COLD route leaves declared world bounds");
            } else {
                var geographic = (io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) journey;
                var point = geographic.pointAt(geographic.departedAtTick()); var contact = body.location().contact();
                if (geographic.paused() || Math.abs(point.x() - contact.x()) > 1e-7 || Math.abs(point.y() - contact.feetY()) > 1e-7
                        || Math.abs(point.z() - contact.z()) > 1e-7)
                    throw new IllegalArgumentException("geographic departure must retain the exact confirmed contact");
                for (var waypoint : geographic.trajectory().corridor().points())
                    if (waypoint.x() < bounds.minX() || waypoint.x() >= bounds.maxXExclusive()
                            || waypoint.z() < bounds.minZ() || waypoint.z() >= bounds.maxZExclusive())
                        throw new IllegalArgumentException("geographic corridor leaves world bounds");
            }
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(started.travel()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicPaused paused) {
            if (!travel.equals(Optional.of(paused.expected()))) throw new IllegalArgumentException("pause names another trajectory");
            var previous = paused.expected();
            var journey = ((io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) previous.journey()).pause(paused.atTick());
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(new ActorColdTravel(previous.grant(), journey, previous.vacancy())));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicContinued continued) {
            if (!travel.equals(Optional.of(continued.expected()))) throw new IllegalArgumentException("continuation lost its paused trajectory");
            continued.expected().vacancy().require(body);
            for (var point : continued.continuation().trajectory().corridor().points())
                if (point.x() < bounds.minX() || point.x() >= bounds.maxXExclusive()
                        || point.z() < bounds.minZ() || point.z() >= bounds.maxZExclusive())
                    throw new IllegalArgumentException("continued corridor leaves world bounds");
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(continued.continued()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicInvalidated invalidated) {
            if (!travel.equals(Optional.of(invalidated.expected()))) throw new IllegalArgumentException("obsolete forecast is no longer current");
            invalidated.expected().vacancy().require(body);
            var origin = ((io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) invalidated.expected().journey()).trajectory().corridor().points().getFirst();
            var contact = body.location().contact();
            if (Math.abs(origin.x()-contact.x()) > 1e-7 || Math.abs(origin.y()-contact.feetY()) > 1e-7 || Math.abs(origin.z()-contact.z()) > 1e-7)
                throw new IllegalArgumentException("cannot invalidate forecast after a different physical contact");
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicApproached approached) {
            if (!travel.equals(Optional.of(approached.expected()))) throw new IllegalArgumentException("approach lost the frozen forecast");
            approached.expected().vacancy().require(body);
            var route = (io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute) approached.local().journey();
            for (var surface : route.route()) if (!bounds.contains(surface.support())) throw new IllegalArgumentException("local forecast approach leaves world bounds");
            var moved = new ActorBodyState(body.owner(), body.location().withColdContact(approached.entry()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.of(approached.local()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicLanded landed) {
            if (!travel.equals(Optional.of(landed.expected())) || !bounds.contains(landed.contact().support().support()))
                throw new IllegalArgumentException("landing lost the retained trajectory or world bounds");
            var moved = new ActorBodyState(body.owner(), body.location().withColdContact(landed.contact()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.TravelCheckpointed checkpoint) {
            if (!travel.equals(Optional.of(checkpoint.expected()))) throw new IllegalArgumentException("body checkpoint names another retained trajectory");
            var surface = ((io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute) checkpoint.expected().journey()).route().get(checkpoint.routeIndex());
            var moved = new ActorBodyState(body.owner(), body.location().withBody(io.farfrontier.palemirror.frontier.v3.model.BodyPosition.above(surface)), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (travel.isPresent()) throw new IllegalArgumentException("physical admission must first checkpoint the retained COLD trajectory");
        return new ActorBodyOwnerState(event.apply(body, bounds), Optional.of(event), Optional.empty());
    }
}
