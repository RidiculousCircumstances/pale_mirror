package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration;
import io.farfrontier.palemirror.frontier.v3.persistence.WorldRegistrationCodec;
import java.util.Objects;
import java.util.Optional;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** One sealed native-world registration. Recovering the same value cannot issue a second registration event. */
public final class PersistentWorldRegistration extends EventSourcedBehavior<PersistentWorldRegistration.Command, WorldRegistration, Optional<WorldRegistration>> {
    public sealed interface Command permits OwnerStop, Register, Read { }
    public record Register(WorldRegistration declaration, ActorRef<Receipt> reply) implements Command {
        public Register { Objects.requireNonNull(declaration); Objects.requireNonNull(reply); }
    }
    public record Read(ActorRef<Receipt> reply) implements Command { public Read { Objects.requireNonNull(reply); } }
    public enum Status { EMPTY, REGISTERED, CONFLICT }
    public record Receipt(Status status, Optional<WorldRegistration> registration) { }
    private final WorldRegistration expected;
    public static Behavior<Command> create(WorldRegistration expected) {
        Objects.requireNonNull(expected);
        return Behaviors.setup(context -> new PersistentWorldRegistration(expected));
    }
    private PersistentWorldRegistration(WorldRegistration expected) {
        super(OwnerPersistenceIds.id(expected.incarnation(), expected.owner(), OwnerPersistenceIds.Record.WORLD_REGISTRATION));
        this.expected = expected;
    }
    @Override public Optional<WorldRegistration> emptyState() { return Optional.empty(); }
    @Override public CommandHandler<Command, WorldRegistration, Optional<WorldRegistration>> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(state.isPresent() ? Status.REGISTERED : Status.EMPTY, state)))
                .onCommand(Register.class, (state, command) -> {
                    if (!command.declaration().equals(expected) || state.filter(value -> !value.equals(expected)).isPresent())
                        return Effect().reply(command.reply(), new Receipt(Status.CONFLICT, state));
                    if (state.isPresent()) return Effect().reply(command.reply(), new Receipt(Status.REGISTERED, state));
                    return Effect().persist(expected).thenReply(command.reply(), next -> new Receipt(Status.REGISTERED, next));
                }).build();
    }
    @Override public EventHandler<Optional<WorldRegistration>, WorldRegistration> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> {
            if (state.isPresent() || !event.equals(expected)) throw new IllegalStateException("world registration journal contradicts its native address or genesis");
            return Optional.of(event);
        });
    }
    @Override public EventAdapter<WorldRegistration, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(WorldRegistration event) { return WorldRegistrationCodec.encode(event); }
            @Override public String manifest(WorldRegistration event) { return ""; }
            @Override public EventSeq<WorldRegistration> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported world registration manifest");
                return EventSeq.single(WorldRegistrationCodec.decode(bytes));
            }
        };
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(16); }
}
