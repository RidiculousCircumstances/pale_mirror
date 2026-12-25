package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrontierWireTagsTest {
    @Test
    void explicitTagsPreserveHistoricCodesWithoutEnumDeclarationOrder() {
        assertEquals(0, ActorLifeStatus.ALIVE.wireTag());
        assertEquals(1, ActorLifeStatus.DEAD.wireTag());
        assertEquals(5, SceneLeaseStatus.CONFLICT.wireTag());
        assertEquals(13, PhysicalIntentKind.HIVE_NUTRIENT_ARRIVAL.wireTag());
        assertEquals(3, PhysicalIntentStatus.UNKNOWN_AFTER_RESTART.wireTag());
        assertEquals(13, PhysicalPostcondition.HIVE_NUTRIENT_ARRIVED_OBSERVED.wireTag());
        assertEquals(10, HiveOrganKind.GANGLION.wireTag());
        assertEquals(11, HiveOrganKind.RELAY.wireTag());
        assertEquals(10, BioformChassis.RUNT.wireTag());
        assertEquals(12, BioformChassis.SENTINEL.wireTag());
        assertEquals(10, BioformMutation.EXPLOSIVE.wireTag());
        assertEquals(15, BioformAssignment.DEFEND.wireTag());
        assertEquals(16, BioformAssignment.ASSAULT.wireTag());
        assertEquals(7, FrontierWireTags.tag(ServiceAccessDemand.Kind.ENGINEERING_EQUIPMENT));
        assertEquals(8, FrontierWireTags.tag(ServiceAccessDemand.Kind.DEFENDER_EQUIPMENT));
        assertThrows(IllegalArgumentException.class, () -> FrontierWireTags.require(ServiceAccessDemand.Kind.class, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FrontierWireTags.require(HiveOrganKind.class, 0),
                "the retired HEART byte must never become GANGLION");
        assertThrows(IllegalArgumentException.class, () -> FrontierWireTags.require(PhysicalIntentKind.class, 10),
                "retired cargo-loading tag cannot dispatch another physical effect");
        assertThrows(IllegalArgumentException.class,
                () -> FrontierWireTags.require(SceneLeaseStatus.class, 127));
    }

    @Test
    void everyRegisteredEnumValueRoundTripsThroughItsExplicitTag() {
        for (Class<?> type : FrontierWireTags.types()) assertRoundTrip(type);
    }

    @Test
    void historicCompanyPayloadBytesDecodeWithTheirOriginalTags() throws Exception {
        Company company = new Company(new SubjectId("company:legacy"), new SubjectId("settlement:legacy"),
                new SubjectId("resident:legacy"), CompanyPurpose.WORKS, CompanyStatus.DISSOLVED, 42L);
        // These historical fixture fields are ASCII: writeUTF preserves their exact length and bytes.
        var buffer = new java.io.ByteArrayOutputStream();
        try (var output = new java.io.DataOutputStream(buffer)) {
            output.writeUTF(company.id().value());
            output.writeUTF(company.settlementId().value());
            output.writeUTF(company.founderId().value());
            output.writeByte(0); // historic CompanyPurpose.WORKS tag
            output.writeByte(2); // historic CompanyStatus.DISSOLVED tag
            output.writeLong(company.registeredAtTick());
        }
        byte[] historic = buffer.toByteArray();

        assertEquals(new CompanyRegistered(company), FrontierWorldRuntimeDefinition.payloadCodecs().decode(
                "frontier.company_registered", historic));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void assertRoundTrip(Class<?> type) {
        for (Object candidate : type.getEnumConstants()) {
            Enum<?> value = (Enum<?>) candidate;
            assertEquals(value, FrontierWireTags.require((Class) type, FrontierWireTags.tag(value)));
        }
    }
}
