package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** Durable activity facts, never callbacks or native Minecraft effects. */
public sealed interface ResidentAuthorityEvent {
    ResidentAuthorityState apply(ResidentAuthorityState state);

    record Opened(ResidentAuthorityChange change) implements ResidentAuthorityEvent {
        public Opened { Objects.requireNonNull(change); }
        @Override public ResidentAuthorityState apply(ResidentAuthorityState state) { return state.opened(change); }
    }
    record Checkpointed(ResidentAuthorityChange.Checkpoint acknowledgement) implements ResidentAuthorityEvent {
        public Checkpointed { Objects.requireNonNull(acknowledgement); }
        @Override public ResidentAuthorityState apply(ResidentAuthorityState state) { return state.checkpointed(acknowledgement); }
    }
    record Completed(ResidentAuthorityChange change) implements ResidentAuthorityEvent {
        public Completed { Objects.requireNonNull(change); }
        @Override public ResidentAuthorityState apply(ResidentAuthorityState state) {
            if (!state.pending().orElseThrow().change().equals(change))
                throw new IllegalArgumentException("completion belongs to another retained transition");
            return state.completed();
        }
    }
    record Died(ResidentDeathNotice notice) implements ResidentAuthorityEvent {
        public Died { Objects.requireNonNull(notice); }
        @Override public ResidentAuthorityState apply(ResidentAuthorityState state) {
            return state.died(notice);
        }
    }
    record Retired(ResidentAuthorityChange.Retire change) implements ResidentAuthorityEvent {
        public Retired { Objects.requireNonNull(change); }
        @Override public ResidentAuthorityState apply(ResidentAuthorityState state) { return state.retired(change); }
    }
}
