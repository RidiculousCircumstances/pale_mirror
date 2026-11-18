package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.UUID;
import org.apache.pekko.persistence.typed.PersistenceId;

/** Bounded storage keys preserve full domain identities in their typed payloads. */
final class OwnerPersistenceIds {
    enum Record {
        ACTIVITY("resident-authority", CanonicalOwnerId.Kind.ACTOR_EXECUTION),
        BODY("resident-body", CanonicalOwnerId.Kind.PHYSICAL_EXECUTION),
        BODY_DEATH_DELIVERY("body-death-delivery", CanonicalOwnerId.Kind.PHYSICAL_EXECUTION),
        EQUIPMENT("exact-equipment", CanonicalOwnerId.Kind.EXACT_CUSTODY),
        RESOURCES("fungible-stock", CanonicalOwnerId.Kind.RESOURCE_CUSTODY),
        SECURITY("settlement-security", CanonicalOwnerId.Kind.SETTLEMENT_SECURITY),
        ECONOMY("settlement-economy", CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY),
        HOUSEHOLD("settlement-household", CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY),
        STATION("production-station", CanonicalOwnerId.Kind.PRODUCTION_STATION),
        LAND("land-use", CanonicalOwnerId.Kind.LAND_USE),
        CULTIVATION("cultivation", CanonicalOwnerId.Kind.CULTIVATION),
        FORESTRY("forestry", CanonicalOwnerId.Kind.FORESTRY),
        EXTRACTION("extraction", CanonicalOwnerId.Kind.EXTRACTION),
        CLINICAL("clinical", CanonicalOwnerId.Kind.CLINICAL),
        BEHAVIOUR("resident-behaviour", CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR),
        LOGISTICS("logistics", CanonicalOwnerId.Kind.LOGISTICS),
        FINANCE("finance", CanonicalOwnerId.Kind.FINANCE),
        TRADE("trade", CanonicalOwnerId.Kind.TRADE),
        TRANSPORT("transport", CanonicalOwnerId.Kind.TRANSPORT),
        COMBAT("mechanical-combat", CanonicalOwnerId.Kind.COMBAT),
        ENCOUNTER("combat-coordination", CanonicalOwnerId.Kind.COMBAT_COORDINATION),
        WORLD_REGISTRATION("world-registration", CanonicalOwnerId.Kind.WORLD_REGISTRATION);
        private final String namespace;
        private final CanonicalOwnerId.Kind ownerKind;
        Record(String namespace, CanonicalOwnerId.Kind ownerKind) { this.namespace = namespace; this.ownerKind = ownerKind; }
    }
    private OwnerPersistenceIds() { }
    static String entityType(UUID incarnation,Record record) {
        Objects.requireNonNull(incarnation);Objects.requireNonNull(record);return record.namespace+"-"+incarnation;
    }
    static PersistenceId id(UUID incarnation, CanonicalOwnerId owner, Record record) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(owner); Objects.requireNonNull(record);
        if (owner.kind() != record.ownerKind) throw new IllegalArgumentException("storage record does not belong to this canonical owner kind");
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(owner.world().value().getBytes(StandardCharsets.UTF_8)); digest.update((byte) 0);
            digest.update(owner.subject().value().getBytes(StandardCharsets.UTF_8));
            return PersistenceId.of(entityType(incarnation,record), java.util.HexFormat.of().formatHex(digest.digest()));
        } catch (NoSuchAlgorithmException failure) { throw new IllegalStateException("Java SHA-256 is unavailable", failure); }
    }
}
