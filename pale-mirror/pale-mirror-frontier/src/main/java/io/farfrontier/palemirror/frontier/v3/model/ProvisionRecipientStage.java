package io.farfrontier.palemirror.frontier.v3.model;

/**
 * Durable outcome of one named person's allocation in a provision cycle.
 *
 * <p>The stage is owned by {@link HumanPopulation}'s provision record.  It is
 * deliberately not a nutrition state, inventory claim, or a Scene-local
 * counter: the only transition to {@code CONSUMED} is the matching owned
 * allocation receipt.</p>
 */
public enum ProvisionRecipientStage {
    SCHEDULED,
    SERVED,
    CONSUMED,
    MISSED,
    CONFLICTED;

    public boolean terminal() {
        return this == CONSUMED || this == MISSED || this == CONFLICTED;
    }

    public int wireTag() { return FrontierWireTags.tag(this); }
}
