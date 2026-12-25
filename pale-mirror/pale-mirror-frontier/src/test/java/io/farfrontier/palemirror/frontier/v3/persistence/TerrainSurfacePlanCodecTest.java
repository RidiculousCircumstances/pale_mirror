package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.TerrainSurfacePlan;
import io.farfrontier.palemirror.frontier.v3.worldgen.InitialSitePreparation;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainSurfacePlanCodecTest {
    private static DataInputStream input(byte[] data) {return new DataInputStream(new ByteArrayInputStream(data));}
    @Test void authoredTerrainRetainsAnExplicitNoPreparationDeclaration()throws Exception {
        var plan=TerrainSurfacePlan.uniform(63);var bytes=new ByteArrayOutputStream();
        TerrainSurfacePlanCodec.write(new DataOutputStream(bytes),plan);
        assertEquals(plan,TerrainSurfacePlanCodec.read(input(bytes.toByteArray()),InitialSitePreparation.NONE));
    }
    @Test void missingForeignAndUnknownPermissionFailBeforeReadingAnyTerrainBody() {
        assertThrows(IllegalArgumentException.class,()->TerrainSurfacePlanCodec.read(input(new byte[]{1,1}),InitialSitePreparation.VANILLA_FOLIAGE_V1));
        assertThrows(IllegalArgumentException.class,()->TerrainSurfacePlanCodec.read(input(new byte[]{1,2}),InitialSitePreparation.NONE));
        assertThrows(IllegalArgumentException.class,()->TerrainSurfacePlanCodec.read(input(new byte[]{1,99}),InitialSitePreparation.VANILLA_FOLIAGE_V1));
    }
    @Test void oldStateGrammarCannotSupplyAnInventedPreparationDefault()throws Exception {
        var bytes=new ByteArrayOutputStream();FrontierStateSchema.write(new DataOutputStream(bytes));
        var old=bytes.toByteArray();old[4]=(byte)(354>>8);old[5]=(byte)354;
        assertThrows(IllegalArgumentException.class,()->FrontierStateSchema.read(input(old)));
    }
}
